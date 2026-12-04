package com.github.sbadolankaur.rpg.engine.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrapMovementTest {
  private static final Cell ORIGIN = new Cell(0, 0);
  private static final TrapMovement.Direction EAST = TrapMovement.direction(ORIGIN, new Cell(4, 0));
  private static final CostGrid OPEN = new CostGrid(Collections.nCopies(20, "1".repeat(20)));

  @Test
  void speedUsesTheSameStraightAndDiagonalCostsAsCreatureMovement() {
    assertThat(turn(OPEN, ORIGIN, EAST).destination()).isEqualTo(new Cell(12, 0));
    var diagonal = TrapMovement.direction(ORIGIN, new Cell(7, 7));
    assertThat(turn(OPEN, ORIGIN, diagonal).destination()).isEqualTo(new Cell(12, 12));
    assertThat(
            TrapMovement.turn(OPEN, ORIGIN, 2, diagonal, 60, DistanceMetric.ALTERNATING, true)
                .destination())
        .isEqualTo(new Cell(8, 8));
    assertThat(
            TrapMovement.turn(OPEN, ORIGIN, 2, diagonal, 60, DistanceMetric.TRUE_DIAGONAL, true)
                .destination())
        .isEqualTo(new Cell(8, 8));
    assertThat(
            turn(new CostGrid(Collections.nCopies(20, "2".repeat(20))), ORIGIN, EAST).destination())
        .isEqualTo(new Cell(12, 0));
  }

  @Test
  void aWallOrTheMapBoundaryFinishesTheTrapBeforeItEntersTheBlockedSpace() {
    var wall = new CostGrid(Collections.nCopies(20, "1".repeat(8) + "0" + "1".repeat(11)));
    var stopped = turn(wall, ORIGIN, EAST);
    assertThat(stopped.destination()).isEqualTo(new Cell(6, 0));
    assertThat(stopped.finished()).isTrue();
    var edge = turn(OPEN, new Cell(18, 0), EAST);
    assertThat(edge.finished()).isTrue();
    assertThat(edge.steps()).isEmpty();
  }

  @Test
  void onlyNewOverlapIsContact() {
    var path = turn(OPEN, ORIGIN, EAST).steps();
    assertThat(contacts(path, new Cell(3, 0))).containsExactly(new Cell(2, 0));
    assertThat(contacts(path, new Cell(3, 1))).containsExactly(new Cell(2, 0));
    assertThat(contacts(path, new Cell(3, 2))).isEmpty();
    assertThat(contacts(path, ORIGIN)).isEmpty();
  }

  @Test
  void directionMustBeOneOfEightRaysFromTheOrigin() {
    assertThatThrownBy(() -> TrapMovement.direction(ORIGIN, new Cell(2, 1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TrapMovement.direction(ORIGIN, ORIGIN))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static TrapMovement.Turn turn(
      CostGrid grid, Cell start, TrapMovement.Direction direction) {
    return TrapMovement.turn(grid, start, 2, direction, 60, DistanceMetric.EQUAL_COST, false);
  }

  private static List<Cell> contacts(List<TrapMovement.Step> steps, Cell target) {
    return steps.stream()
        .filter(step -> step.contacts(2, new GridSpace(target, 1)))
        .map(TrapMovement.Step::to)
        .toList();
  }
}
