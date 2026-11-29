package com.github.sbadolankaur.rpg.engine.grid.movement;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.PathRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PathValidatorTest {
  private static PathRequest request(
      String corners, int budget, List<String> rows, List<Object> noStop) {
    return PathRequest.parse(
        Map.of(
            "corners",
            corners,
            "width",
            rows.getFirst().length(),
            "height",
            rows.size(),
            "cells",
            rows,
            "noStop",
            noStop,
            "start",
            List.of(0, 0),
            "goal",
            List.of(2, 0),
            "budget",
            budget),
        true);
  }

  private static List<Cell> line() {
    return List.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0));
  }

  @Test
  void aGoodPathIsValidWithItsCost() {
    var verdict =
        PathValidator.validate(
            request("forbid_if_blocked", 300, List.of("121", "111"), List.of()), line());
    assertThat(verdict.valid()).isTrue();
    assertThat(verdict.cost()).isEqualTo(300);
  }

  @Test
  void aPathOverTheBudgetIsRefused() {
    var verdict =
        PathValidator.validate(
            request("forbid_if_blocked", 299, List.of("121", "111"), List.of()), line());
    assertThat(verdict.reason()).isEqualTo(PathValidator.OVER_BUDGET);
  }

  @Test
  void aPathThatStartsElsewhereOrIsEmptyIsRefused() {
    var request = request("forbid_if_blocked", 1000, List.of("111"), List.of());
    assertThat(PathValidator.validate(request, List.of()).reason()).isEqualTo(PathValidator.EMPTY);
    assertThat(PathValidator.validate(request, List.of(new Cell(1, 0), new Cell(2, 0))).reason())
        .isEqualTo(PathValidator.WRONG_START);
  }

  @Test
  void aJumpOrANonContinuousPathIsRefused() {
    var request = request("forbid_if_blocked", 1000, List.of("111"), List.of());
    assertThat(PathValidator.validate(request, List.of(new Cell(0, 0), new Cell(2, 0))).reason())
        .isEqualTo(PathValidator.NOT_CONTINUOUS);
    assertThat(
            PathValidator.validate(request, List.of(new Cell(0, 0), new Cell(0, 0), new Cell(2, 0)))
                .reason())
        .isEqualTo(PathValidator.NOT_CONTINUOUS);
  }

  @Test
  void aCellOutsideTheGridIsRefused() {
    var request = request("forbid_if_blocked", 1000, List.of("111"), List.of());
    assertThat(PathValidator.validate(request, List.of(new Cell(0, 0), new Cell(0, -1))).reason())
        .isEqualTo(PathValidator.OUTSIDE_THE_GRID);
  }

  @Test
  void aBlockedCellIsRefused() {
    var request = request("forbid_if_blocked", 1000, List.of("101", "111"), List.of());
    assertThat(PathValidator.validate(request, line()).reason())
        .isEqualTo(PathValidator.BLOCKED_CELL);
  }

  @Test
  void aPathMustEndOnTheGoalAndOnACellWhereItMayStop() {
    var request = request("forbid_if_blocked", 1000, List.of("111"), List.of(List.of(1, 0)));
    assertThat(PathValidator.validate(request, List.of(new Cell(0, 0), new Cell(1, 0))).reason())
        .isEqualTo(PathValidator.WRONG_GOAL);
    var stopOnNoStop =
        PathRequest.parse(
            Map.of(
                "width",
                3,
                "height",
                1,
                "cells",
                List.of("111"),
                "noStop",
                List.<Object>of(List.of(1, 0)),
                "start",
                List.of(0, 0),
                "budget",
                1000),
            false);
    assertThat(
            PathValidator.validate(stopOnNoStop, List.of(new Cell(0, 0), new Cell(1, 0))).reason())
        .isEqualTo(PathValidator.CANNOT_STOP);
    assertThat(PathValidator.validate(request, line()).valid()).isTrue();
  }

  @Test
  void aDiagonalStepCannotCutABlockedCornerUnlessAllowed() {
    var corner = List.of("11", "01");
    var cut = List.of(new Cell(0, 0), new Cell(1, 1));
    var forbid =
        PathRequest.parse(
            Map.of(
                "width", 2, "height", 2, "cells", corner, "start", List.of(0, 0), "budget", 1000),
            false);
    var allow =
        PathRequest.parse(
            Map.of(
                "corners",
                "allow",
                "width",
                2,
                "height",
                2,
                "cells",
                corner,
                "start",
                List.of(0, 0),
                "budget",
                1000),
            false);
    assertThat(PathValidator.validate(forbid, cut).reason()).isEqualTo(PathValidator.CUT_CORNER);
    assertThat(PathValidator.validate(allow, cut).valid()).isTrue();
  }
}
