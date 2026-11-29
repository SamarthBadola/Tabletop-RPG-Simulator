package com.github.sbadolankaur.rpg.engine.grid.movement;

import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.id;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReachGeometryTest {
  private static final CreatureSize M = CreatureSize.MEDIUM;

  private static Threat threat(long n, int x, int y, CreatureSize size, int reach) {
    return new Threat(id(n), new Cell(x, y), size, reach);
  }

  @Test
  void distanceFollowsTheCampaignMetric() {
    var origin = new Cell(0, 0);
    assertThat(ReachGeometry.distance(Metric.EQUAL_COST, origin, M, new Cell(1, 1), M))
        .isEqualTo(100);
    assertThat(ReachGeometry.distance(Metric.TRUE_DIAGONAL, origin, M, new Cell(1, 1), M))
        .isEqualTo(141);
    // Three diagonal squares of gap: 5 + 10 + 5 feet.
    assertThat(ReachGeometry.distance(Metric.ALTERNATING, origin, M, new Cell(3, 3), M))
        .isEqualTo(400);
    assertThat(ReachGeometry.distance(Metric.EQUAL_COST, origin, M, new Cell(0, 0), M)).isZero();
  }

  @Test
  void distanceIsMeasuredBetweenFootprintsNotAnchors() {
    var large = CreatureSize.LARGE;
    assertThat(ReachGeometry.distance(Metric.EQUAL_COST, new Cell(0, 0), large, new Cell(2, 0), M))
        .isEqualTo(100);
    assertThat(ReachGeometry.distance(Metric.EQUAL_COST, new Cell(0, 0), large, new Cell(1, 1), M))
        .isZero();
  }

  @Test
  void aMoverThatWalksAwayLeavesTheReachAtTheStepThatLeavesIt() {
    var path = List.of(new Cell(1, 1), new Cell(1, 2), new Cell(1, 3));
    var guard = threat(1, 1, 0, M, 5);
    assertThat(ReachGeometry.leaves(Metric.EQUAL_COST, M, path, List.of(guard)))
        .containsExactly(id(1));
  }

  @Test
  void movingWithinALongReachOrIntoReachProvokesNothing() {
    var guard = threat(1, 0, 0, M, 10);
    var inside = List.of(new Cell(2, 0), new Cell(1, 0));
    assertThat(ReachGeometry.leaves(Metric.EQUAL_COST, M, inside, List.of(guard))).isEmpty();
    var approaching = List.of(new Cell(4, 0), new Cell(3, 0), new Cell(2, 0));
    assertThat(ReachGeometry.leaves(Metric.EQUAL_COST, M, approaching, List.of(guard))).isEmpty();
  }

  @Test
  void eachCreatureIsListedOnceInTheOrderOfTheStepsThatLeaveItsReach() {
    var path =
        List.of(
            new Cell(2, 1),
            new Cell(3, 1),
            new Cell(4, 1),
            new Cell(5, 1),
            new Cell(6, 1),
            new Cell(7, 1));
    var near = threat(1, 3, 0, M, 5);
    var far = threat(2, 5, 0, M, 5);
    var untouched = threat(3, 2, 8, M, 5);
    assertThat(ReachGeometry.leaves(Metric.EQUAL_COST, M, path, List.of(far, near, untouched)))
        .containsExactly(id(1), id(2));
  }

  @Test
  void aSwarmWithReachZeroThreatensOnlyItsOwnSpace() {
    var swarm = threat(1, 1, 1, M, 0);
    var path = List.of(new Cell(1, 1), new Cell(1, 2));
    assertThat(ReachGeometry.leaves(Metric.EQUAL_COST, M, path, List.of(swarm)))
        .containsExactly(id(1));
    var beside = List.of(new Cell(0, 1), new Cell(0, 2));
    assertThat(ReachGeometry.leaves(Metric.EQUAL_COST, M, beside, List.of(swarm))).isEmpty();
  }

  @Test
  void aLargeCreatureThreatensFromItsWholeFootprint() {
    var giant = threat(1, 0, 0, CreatureSize.LARGE, 5);
    var path = List.of(new Cell(2, 1), new Cell(3, 1));
    assertThat(ReachGeometry.leaves(Metric.EQUAL_COST, M, path, List.of(giant)))
        .containsExactly(id(1));
  }
}
