package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JavaPathfinderTest {
  private static final Limits UNTIMED = Limits.standard(() -> 0L);

  private static PathRequest open(
      String metric, int parity, int budget, int goalX, int goalY, int size) {
    var rows = new ArrayList<String>();
    for (int y = 0; y < size; y++) rows.add("1".repeat(size));
    return PathRequest.parse(
        Map.of(
            "metric", metric,
            "parity", parity,
            "width", size,
            "height", size,
            "cells", rows,
            "start", List.of(0, 0),
            "goal", List.of(goalX, goalY),
            "budget", budget),
        true);
  }

  @Test
  void aTrueDiagonalMoveOfSpeedThirtyFitsFourDiagonalsAtFiveSixtyFour() {
    var four = JavaPathfinder.path(open("true_diagonal", 0, 600, 4, 4, 6), UNTIMED);
    assertThat(four.found()).isTrue();
    assertThat(four.cost()).isEqualTo(564);
    var five = JavaPathfinder.path(open("true_diagonal", 0, 600, 5, 5, 6), UNTIMED);
    assertThat(five.found()).isFalse();
    assertThat(five.reason()).isEqualTo(PathResult.NO_PATH_WITHIN_BUDGET);
  }

  @Test
  void theAlternatingRuleFitsFourDiagonalsFromEitherParity() {
    for (int parity : new int[] {0, 1}) {
      var result = JavaPathfinder.path(open("alternating", parity, 600, 4, 4, 6), UNTIMED);
      assertThat(result.found()).isTrue();
      assertThat(result.cost()).isEqualTo(600);
    }
  }

  @Test
  void theFirstDiagonalCostsTwoHundredFromAnOddParity() {
    assertThat(JavaPathfinder.path(open("alternating", 0, 600, 1, 1, 6), UNTIMED).cost())
        .isEqualTo(100);
    assertThat(JavaPathfinder.path(open("alternating", 1, 600, 1, 1, 6), UNTIMED).cost())
        .isEqualTo(200);
  }

  @Test
  void theSameRequestGivesTheSamePathEveryTime() {
    var first = JavaPathfinder.path(open("equal_cost", 0, 2000, 5, 3, 8), UNTIMED);
    var second = JavaPathfinder.path(open("equal_cost", 0, 2000, 5, 3, 8), UNTIMED);
    assertThat(second).isEqualTo(first);
    assertThat(first.path().getFirst()).isEqualTo(new Cell(0, 0));
    assertThat(first.path().getLast()).isEqualTo(new Cell(5, 3));
  }

  /**
   * A grid whose goal at (30,30) sits inside a closed ring of walls, so the search must run out.
   */
  private static PathRequest enclosed() {
    var rows = new ArrayList<String>();
    for (int y = 0; y < 60; y++) {
      var row = new StringBuilder("1".repeat(60));
      if (y >= 29 && y <= 31) {
        for (int x = 29; x <= 31; x++) {
          if (x != 30 || y != 30) row.setCharAt(x, '0');
        }
      }
      rows.add(row.toString());
    }
    return PathRequest.parse(
        Map.of(
            "width",
            60,
            "height",
            60,
            "cells",
            rows,
            "start",
            List.of(0, 0),
            "goal",
            List.of(30, 30),
            "budget",
            10_000_000),
        true);
  }

  @Test
  void theExpansionCapStopsTheSearch() {
    var result = JavaPathfinder.path(enclosed(), new Limits(500, 200_000_000L, () -> 0L));
    assertThat(result.found()).isFalse();
    assertThat(result.reason()).isEqualTo(PathResult.EXPANSION_CAP);
    assertThat(result.expansions()).isEqualTo(500);
  }

  @Test
  void theDeadlineIsReadFromTheInjectedClockEveryThousandAndTwentyFourExpansions() {
    long[] now = {0};
    var result =
        JavaPathfinder.path(
            enclosed(), new Limits(100_000, 200_000_000L, () -> now[0] += 300_000_000L));
    assertThat(result.found()).isFalse();
    assertThat(result.reason()).isEqualTo(PathResult.DEADLINE);
    assertThat(result.expansions()).isEqualTo(1024);
  }

  @Test
  void aReachQueryNeverFailsBecauseOfTheBudget() {
    var request =
        PathRequest.parse(
            Map.of(
                "width", 3,
                "height", 1,
                "cells", List.of("111"),
                "start", List.of(0, 0),
                "budget", 0),
            false);
    var reach = JavaPathfinder.reach(request);
    assertThat(reach.cost(0, 0)).isZero();
    assertThat(reach.cost(1, 0)).isEqualTo(-1);
    assertThat(reach.stop()).containsExactly("100");
  }
}
