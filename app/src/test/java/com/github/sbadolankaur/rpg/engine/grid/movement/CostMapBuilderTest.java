package com.github.sbadolankaur.rpg.engine.grid.movement;

import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.id;
import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.map;
import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.mover;
import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.occupant;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.List;
import org.junit.jupiter.api.Test;

class CostMapBuilderTest {
  @Test
  void anOpenMapStaysOpenForAMediumCreature() {
    var built =
        CostMapBuilder.build(map("111", "121", "101"), mover(CreatureSize.MEDIUM), List.of());
    assertThat(built.multiplier(0, 0)).isEqualTo(1);
    assertThat(built.multiplier(1, 1)).isEqualTo(2);
    assertThat(built.blocked(1, 2)).isTrue();
    assertThat(built.noStop(0, 0)).isFalse();
  }

  @Test
  void anAlliesSpaceIsDifficultAndCannotBeEndedIn() {
    var built =
        CostMapBuilder.build(
            map("111", "111"),
            mover(CreatureSize.MEDIUM),
            List.of(occupant(1, 2, 0, CreatureSize.MEDIUM, false)));
    assertThat(built.multiplier(2, 0)).isEqualTo(2);
    assertThat(built.noStop(2, 0)).isTrue();
    assertThat(built.multiplier(1, 0)).isEqualTo(1);
  }

  @Test
  void aHostileCreatureOfTheSameSizeBlocksTheSpace() {
    var built =
        CostMapBuilder.build(
            map("111"),
            mover(CreatureSize.MEDIUM),
            List.of(occupant(1, 1, 0, CreatureSize.MEDIUM, true)));
    assertThat(built.blocked(1, 0)).isTrue();
  }

  @Test
  void aHostileCreatureTwoSizesAwayCanBePassedThroughButNotEndedIn() {
    var built =
        CostMapBuilder.build(
            map("111", "111", "111"),
            mover(CreatureSize.LARGE),
            List.of(occupant(1, 2, 0, CreatureSize.TINY, true)));
    assertThat(built.blocked(1, 0)).isFalse();
    assertThat(built.multiplier(1, 0)).isEqualTo(2);
    assertThat(built.noStop(1, 0)).isTrue();
  }

  @Test
  void theMoversOwnSpaceIsNotAnObstacle() {
    var self = new Occupant(id(100), new Cell(0, 0), CreatureSize.MEDIUM, false, false);
    var built = CostMapBuilder.build(map("11"), mover(CreatureSize.MEDIUM), List.of(self));
    assertThat(built.multiplier(0, 0)).isEqualTo(1);
    assertThat(built.noStop(0, 0)).isFalse();
  }

  @Test
  void crawlingAddsOneAndExtrasAdd() {
    var crawler = new Mover(id(100), CreatureSize.MEDIUM, true, false);
    var built = CostMapBuilder.build(map("12"), crawler, List.of());
    assertThat(built.multiplier(0, 0)).isEqualTo(2);
    // One foot of crawling in difficult terrain costs 3 (E-16).
    assertThat(built.multiplier(1, 0)).isEqualTo(3);
  }

  @Test
  void severalDifficultThingsInOneSquareCountOnce() {
    var built =
        CostMapBuilder.build(
            map("12"),
            mover(CreatureSize.MEDIUM),
            List.of(occupant(1, 1, 0, CreatureSize.MEDIUM, false)));
    assertThat(built.multiplier(1, 0)).isEqualTo(2);
  }

  @Test
  void aLargeCreatureNeedsItsWholeFootprintOnTheMap() {
    var built =
        CostMapBuilder.build(map("1111", "1111", "1111"), mover(CreatureSize.LARGE), List.of());
    assertThat(built.blocked(3, 0)).isTrue(); // leaves the map on the right
    assertThat(built.blocked(0, 2)).isTrue(); // leaves the map at the bottom
    assertThat(built.blocked(0, 0)).isFalse();
    assertThat(built.multiplier(0, 0)).isEqualTo(1);
  }

  @Test
  void aLargeCreatureTakesTheHighestMultiplierOfItsFootprint() {
    var built =
        CostMapBuilder.build(map("111", "121", "111"), mover(CreatureSize.LARGE), List.of());
    assertThat(built.multiplier(0, 0)).isEqualTo(2);
    assertThat(built.multiplier(1, 1)).isEqualTo(2);
  }

  @Test
  void aLargeCreatureSqueezesPastAWallAtAnExtraCostButNotOffTheMap() {
    var built =
        CostMapBuilder.build(map("111", "101", "111"), mover(CreatureSize.LARGE), List.of());
    assertThat(built.multiplier(0, 0)).isEqualTo(2);
    // The wall at (1,1) is in the footprint of the anchor (0,0) of a 2 by 2 creature.
    assertThat(built.blocked(0, 0)).isFalse();
    var narrow = CostMapBuilder.build(map("11", "10"), mover(CreatureSize.LARGE), List.of());
    assertThat(narrow.blocked(0, 0)).isFalse();
    assertThat(narrow.multiplier(0, 0)).isEqualTo(2);
    assertThat(narrow.blocked(1, 0)).isTrue();
  }

  @Test
  void aMediumCreatureCannotSqueeze() {
    var built = CostMapBuilder.build(map("10"), mover(CreatureSize.MEDIUM), List.of());
    assertThat(built.blocked(1, 0)).isTrue();
  }

  @Test
  void aSwarmSharesSpacesAndIsNotBlocked() {
    var swarm = new Mover(id(100), CreatureSize.MEDIUM, false, true);
    var built =
        CostMapBuilder.build(
            map("111"), swarm, List.of(occupant(1, 1, 0, CreatureSize.MEDIUM, true)));
    assertThat(built.blocked(1, 0)).isFalse();
    assertThat(built.noStop(1, 0)).isFalse();
    assertThat(built.multiplier(1, 0)).isEqualTo(2);
  }
}
