package com.github.sbadolankaur.rpg.engine.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder.Query;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder.Reason;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JavaPathfinderTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @TestFactory
  List<DynamicTest> matchesEverySuccessfulRequestInTheSharedCorpus() throws IOException {
    var tests = new java.util.ArrayList<DynamicTest>();
    try (var paths = Files.list(Path.of("..", "pathfinder", "contract", "cases"))) {
      for (Path path : paths.filter(file -> file.toString().endsWith(".json")).sorted().toList()) {
        var fixture = JSON.readTree(Files.readString(path));
        if (fixture.path("expect").path("status").asInt() != 200) continue;
        tests.add(DynamicTest.dynamicTest(fixture.path("name").asString(), () -> verify(fixture)));
      }
    }
    assertThat(tests).hasSizeGreaterThanOrEqualTo(30);
    return tests;
  }

  @Test
  void countsOnlyExpandedStatesAndChecksAnInjectedDeadline() {
    var row = "1".repeat(40);
    var rows = new java.util.ArrayList<>(java.util.Collections.nCopies(40, row));
    rows.set(39, "0".repeat(39) + "1");
    rows.set(38, "1".repeat(38) + "00");
    var grid = new CostGrid(rows);
    var query =
        new Query(grid, new Cell(0, 0), DistanceMetric.EQUAL_COST, false, 0, 10_000, Set.of());

    var capped = JavaPathfinder.findPath(query, new Cell(39, 39), 5, () -> false);
    assertThat(capped.reason()).isEqualTo(Reason.EXPANSION_CAP);
    assertThat(capped.expansions()).isEqualTo(5);

    var deadline = JavaPathfinder.findPath(query, new Cell(39, 39), 100_000, () -> true);
    assertThat(deadline.reason()).isEqualTo(Reason.DEADLINE);
    assertThat(deadline.expansions()).isEqualTo(1024);
  }

  @Test
  void validatesThePathAgainstTheCurrentGridAndCarriesDiagonalParity() {
    var start = new Cell(0, 0);
    var middle = new Cell(1, 1);
    var goal = new Cell(2, 2);
    var query =
        new Query(
            new CostGrid(List.of("111", "121", "111")),
            start,
            DistanceMetric.ALTERNATING,
            false,
            1,
            500,
            Set.of());
    var crossing = JavaPathfinder.validate(query, List.of(start, middle, goal));
    assertThat(crossing.cost()).isEqualTo(500);
    assertThat(crossing.parity()).isEqualTo(1);
    assertThatThrownBy(() -> JavaPathfinder.validate(query, List.of(start, goal)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void occupiedCellsBlockEntryButDoNotCountAsWallsForCornerChecks() {
    var start = new Cell(0, 0);
    var goal = new Cell(1, 1);
    var occupiedCosts = new CostGrid(List.of("10", "11"));
    var terrain = new CostGrid(List.of("11", "11"));
    var query =
        new Query(
            occupiedCosts, start, DistanceMetric.EQUAL_COST, false, 0, 100, Set.of(), terrain);
    var path = JavaPathfinder.findPath(query, goal);
    assertThat(path.path()).containsExactly(start, goal);
    assertThat(JavaPathfinder.validate(query, path.path()).cost()).isEqualTo(100);
  }

  @Test
  void aDirectionalStepRuleAppliesToRoutesReachAndValidation() {
    var start = new Cell(1, 0);
    var left = new Cell(0, 0);
    var right = new Cell(2, 0);
    var query =
        new Query(
                new CostGrid(List.of("111")),
                start,
                DistanceMetric.EQUAL_COST,
                false,
                0,
                300,
                Set.of())
            .withStepRule((from, to) -> to.column() <= from.column())
            .withBudget(200);
    assertThat(JavaPathfinder.findPath(query, left).path()).containsExactly(start, left);
    assertThat(JavaPathfinder.findPath(query, right).found()).isFalse();
    assertThat(JavaPathfinder.reach(query).costs()).containsExactly(100, 0, -1);
    assertThatThrownBy(() -> JavaPathfinder.validate(query, List.of(start, right)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static void verify(JsonNode fixture) {
    var request = fixture.path("request");
    var expected = fixture.path("expect").path("body");
    var rows = request.path("cells").values().stream().map(JsonNode::asString).toList();
    var grid = new CostGrid(rows);
    assertThat(grid.width()).isEqualTo(request.path("width").asInt());
    assertThat(grid.height()).isEqualTo(request.path("height").asInt());
    var noStop =
        request.path("noStop").values().stream()
            .map(JavaPathfinderTest::cell)
            .collect(Collectors.toSet());
    var metric =
        DistanceMetric.valueOf(
            request.path("metric").asString("equal_cost").toUpperCase(java.util.Locale.ROOT));
    var query =
        new Query(
            grid,
            cell(request.path("start")),
            metric,
            "allow".equals(request.path("corners").asString()),
            request.path("parity").asInt(0),
            request.path("budget").asInt(),
            noStop);

    if ("/v1/reach".equals(fixture.path("endpoint").asString())) {
      var result = JavaPathfinder.reach(query);
      assertThat(result.width()).isEqualTo(expected.path("width").asInt());
      assertThat(result.height()).isEqualTo(expected.path("height").asInt());
      assertThat(result.costs())
          .containsExactlyElementsOf(
              expected.path("costs").values().stream().map(JsonNode::asInt).toList());
      assertThat(result.stop())
          .containsExactlyElementsOf(
              expected.path("stop").values().stream().map(JsonNode::asString).toList());
      return;
    }

    var result = JavaPathfinder.findPath(query, cell(request.path("goal")));
    assertThat(result.found()).isEqualTo(expected.path("found").asBoolean());
    assertThat(result.expansions()).isEqualTo(expected.path("expansions").asInt());
    if (result.found()) {
      assertThat(result.path())
          .containsExactlyElementsOf(
              expected.path("path").values().stream().map(JavaPathfinderTest::cell).toList());
      assertThat(result.cost()).isEqualTo(expected.path("cost").asInt());
      assertThat(JavaPathfinder.validate(query, result.path()).cost()).isEqualTo(result.cost());
    } else {
      assertThat(result.reason().name()).isEqualTo(expected.path("reason").asString());
    }
  }

  private static Cell cell(JsonNode json) {
    return new Cell(json.get(0).asInt(), json.get(1).asInt());
  }
}
