package com.github.sbadolankaur.rpg.engine.grid.movement;

import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.map;
import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.occupant;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.List;
import org.junit.jupiter.api.Test;

class EligibilityAndPlacementTest {
  @Test
  void aSquareIsEligibleWhenTheWholeFootprintIsOnTheMapFreeAndNotAWall() {
    var terrain = map("111", "101", "121");
    assertThat(Eligibility.eligible(terrain, CreatureSize.MEDIUM, new Cell(0, 0), List.of()))
        .isTrue();
    assertThat(Eligibility.eligible(terrain, CreatureSize.MEDIUM, new Cell(1, 1), List.of()))
        .isFalse();
    assertThat(Eligibility.eligible(terrain, CreatureSize.MEDIUM, new Cell(1, 2), List.of()))
        .isTrue();
    assertThat(Eligibility.eligible(terrain, CreatureSize.LARGE, new Cell(0, 0), List.of()))
        .isFalse();
    assertThat(Eligibility.eligible(terrain, CreatureSize.MEDIUM, new Cell(3, 0), List.of()))
        .isFalse();
  }

  @Test
  void anOccupiedSquareIsNotEligibleAndALargeFootprintCountsEverySquare() {
    var terrain = map("1111", "1111", "1111");
    var occupants = List.of(occupant(1, 2, 1, CreatureSize.MEDIUM, false));
    assertThat(Eligibility.eligible(terrain, CreatureSize.MEDIUM, new Cell(2, 1), occupants))
        .isFalse();
    assertThat(Eligibility.eligible(terrain, CreatureSize.LARGE, new Cell(1, 0), occupants))
        .isFalse();
    assertThat(Eligibility.eligible(terrain, CreatureSize.LARGE, new Cell(0, 0), occupants))
        .isTrue();
  }

  @Test
  void theAnchorsComeInRowMajorOrder() {
    var anchors = Eligibility.anchors(map("11", "10"), CreatureSize.MEDIUM, List.of());
    assertThat(anchors).containsExactly(new Cell(0, 0), new Cell(1, 0), new Cell(0, 1));
  }

  @Test
  void creaturesAreDrawnWithoutReplacementInsideTheRectangle() {
    var terrain = map("1111", "1111");
    var area = new Rectangle(1, 0, 2, 2);
    var first =
        Placement.place(
            terrain,
            List.of(),
            List.of(CreatureSize.MEDIUM, CreatureSize.MEDIUM),
            area,
            bound -> 0);
    assertThat(first.placed()).isTrue();
    assertThat(first.anchors()).containsExactly(new Cell(1, 0), new Cell(2, 0));
    var last =
        Placement.place(
            terrain,
            List.of(),
            List.of(CreatureSize.MEDIUM, CreatureSize.MEDIUM),
            area,
            bound -> bound - 1);
    assertThat(last.anchors()).containsExactly(new Cell(2, 1), new Cell(1, 1));
  }

  @Test
  void theSameRandomValuesPlaceTheSameSquares() {
    var terrain = map("11111", "11111", "11111");
    var area = new Rectangle(0, 0, 5, 3);
    var creatures = List.of(CreatureSize.MEDIUM, CreatureSize.MEDIUM, CreatureSize.MEDIUM);
    var first = Placement.place(terrain, List.of(), creatures, area, bound -> bound / 2);
    var second = Placement.place(terrain, List.of(), creatures, area, bound -> bound / 2);
    assertThat(second).isEqualTo(first);
    assertThat(first.anchors()).doesNotHaveDuplicates();
  }

  @Test
  void tooFewEligibleSquaresPlaceNobodyAndSayHowManyThereAre() {
    var terrain = map("11", "10");
    var result =
        Placement.place(
            terrain,
            List.of(),
            List.of(
                CreatureSize.MEDIUM, CreatureSize.MEDIUM, CreatureSize.MEDIUM, CreatureSize.MEDIUM),
            new Rectangle(0, 0, 2, 2),
            bound -> 0);
    assertThat(result.placed()).isFalse();
    assertThat(result.anchors()).isEmpty();
    assertThat(result.eligibleSquares()).isEqualTo(3);
  }

  @Test
  void aFailedDrawIsRetriedInAnotherOrder() {
    var terrain = map("1111", "1111");
    var area = new Rectangle(0, 0, 4, 2);
    int[] calls = {0};
    var result =
        Placement.place(
            terrain,
            List.of(),
            List.of(CreatureSize.LARGE, CreatureSize.LARGE),
            area,
            bound -> calls[0]++ == 0 ? 1 : 0);
    assertThat(result.placed()).isTrue();
    assertThat(result.anchors()).containsExactlyInAnyOrder(new Cell(2, 0), new Cell(0, 0));
  }

  @Test
  void largeCreaturesThatCanNeverFitPlaceNobody() {
    var result =
        Placement.place(
            map("111", "111"),
            List.of(),
            List.of(CreatureSize.LARGE, CreatureSize.LARGE),
            new Rectangle(0, 0, 3, 2),
            bound -> 0);
    assertThat(result.placed()).isFalse();
    assertThat(result.eligibleSquares()).isEqualTo(2);
  }
}
