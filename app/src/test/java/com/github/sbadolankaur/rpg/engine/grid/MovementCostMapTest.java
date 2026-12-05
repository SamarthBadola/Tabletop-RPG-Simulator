package com.github.sbadolankaur.rpg.engine.grid;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.equipment.CreatureSize;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.util.List;
import org.junit.jupiter.api.Test;

class MovementCostMapTest {
  @Test
  void aLargeAnchorUsesTheWorstCellAndExcludesAnIncompleteFootprint() {
    var terrain = new CostGrid(List.of("1121", "1111", "1011"));
    var map = MovementCostMap.build(terrain, CreatureSize.LARGE, false, false, false, List.of());
    assertThat(map.costs().rows()).containsExactly("1220", "0010", "0000");
  }

  @Test
  void alliesAndSwarmsAreDifficultTerrainAndProneAndSqueezingAddTheirOwnCost() {
    var terrain = new CostGrid(List.of("1211"));
    var ally =
        new MovementCostMap.Occupant(
            new GridSpace(new Cell(1, 0), 1), CreatureSize.MEDIUM, false, false);
    var swarm =
        new MovementCostMap.Occupant(
            new GridSpace(new Cell(2, 0), 1), CreatureSize.MEDIUM, true, true);
    var map =
        MovementCostMap.build(
            terrain, CreatureSize.MEDIUM, false, true, true, List.of(ally, swarm));
    assertThat(map.costs().rows()).containsExactly("3443");
    assertThat(map.noStop()).containsExactly(new Cell(1, 0));
  }

  @Test
  void aHostileSpaceBlocksUnlessTheSizeDifferenceAllowsPassage() {
    var terrain = new CostGrid(List.of("1111"));
    var small =
        new MovementCostMap.Occupant(
            new GridSpace(new Cell(1, 0), 1), CreatureSize.SMALL, true, false);
    var tiny =
        new MovementCostMap.Occupant(
            new GridSpace(new Cell(2, 0), 1), CreatureSize.TINY, true, false);
    var map =
        MovementCostMap.build(
            terrain, CreatureSize.MEDIUM, false, false, false, List.of(small, tiny));
    assertThat(map.costs().rows()).containsExactly("1021");
    assertThat(map.cornerTerrain()).isEqualTo(terrain);
    assertThat(map.noStop()).containsExactly(new Cell(2, 0));
  }

  @Test
  void distanceUsesTheClosestSquaresOfEachFootprintAndTheSelectedMetric() {
    var large = new GridSpace(new Cell(0, 0), 2);
    var distant = new GridSpace(new Cell(3, 3), 1);
    assertThat(large.distanceFt(distant, DistanceMetric.EQUAL_COST)).isEqualByComparingTo("10");
    assertThat(large.distanceFt(distant, DistanceMetric.TRUE_DIAGONAL))
        .isEqualByComparingTo("14.10");
    assertThat(large.distanceFt(distant, DistanceMetric.ALTERNATING)).isEqualByComparingTo("15");
    assertThat(large.distanceFt(new GridSpace(new Cell(1, 1), 1), DistanceMetric.TRUE_DIAGONAL))
        .isEqualByComparingTo("0");
  }

  @Test
  void touchingFootprintsAreFiveFeetApartUnderEveryMetric() {
    var attacker = new GridSpace(new Cell(0, 0), 1);
    var diagonal = new GridSpace(new Cell(1, 1), 1);
    for (var metric : DistanceMetric.values()) {
      assertThat(attacker.distanceFt(new GridSpace(new Cell(1, 0), 1), metric))
          .isEqualByComparingTo("5");
      assertThat(attacker.distanceFt(diagonal, metric)).isEqualByComparingTo("5");
      assertThat(
              new GridSpace(new Cell(0, 0), 2).distanceFt(new GridSpace(new Cell(2, 2), 1), metric))
          .isEqualByComparingTo("5");
    }
    var metric = DistanceMetric.TRUE_DIAGONAL;
    assertThat(attacker.distanceFt(new GridSpace(new Cell(2, 0), 1), metric))
        .isEqualByComparingTo("10");
    assertThat(attacker.distanceFt(new GridSpace(new Cell(2, 1), 1), metric))
        .isGreaterThan(java.math.BigDecimal.TEN);
    assertThat(attacker.distanceFt(new GridSpace(new Cell(2, 2), 1), metric))
        .isGreaterThan(java.math.BigDecimal.TEN);
  }
}
