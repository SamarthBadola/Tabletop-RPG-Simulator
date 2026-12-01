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
    assertThat(large.distance(distant, DistanceMetric.EQUAL_COST)).isEqualTo(200);
    assertThat(large.distance(distant, DistanceMetric.TRUE_DIAGONAL)).isEqualTo(282);
    assertThat(large.distance(distant, DistanceMetric.ALTERNATING)).isEqualTo(300);
    assertThat(large.distance(new GridSpace(new Cell(1, 1), 1), DistanceMetric.TRUE_DIAGONAL))
        .isZero();
  }
}
