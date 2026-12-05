package com.github.sbadolankaur.rpg.engine.grid.geometry;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.dice.SeededRandom;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice.Point;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GridGeometryTest {
  @Test
  void aSingleWallBlocksItsInteriorButNotItsEdgeOrCorner() {
    var wall = Set.of(new Cell(1, 1));
    assertThat(blocked(new Point(1, 3), new Point(11, 3), wall)).isTrue();
    assertThat(blocked(new Point(1, 2), new Point(11, 2), wall)).isFalse();
    assertThat(blocked(new Point(1, 3), new Point(3, 1), wall)).isFalse();
    assertThat(blocked(new Point(1, 3), new Point(2, 2), wall)).isFalse();
  }

  @Test
  void adjacentWallsSealASeamAndDiagonalWallsSealTheirSharedCorner() {
    var seam = Set.of(new Cell(1, 0), new Cell(1, 1));
    assertThat(blocked(new Point(1, 2), new Point(11, 2), seam)).isTrue();
    assertThat(blocked(new Point(2, 1), new Point(2, 11), Set.of(new Cell(0, 1), new Cell(1, 1))))
        .isTrue();

    var diagonal = Set.of(new Cell(0, 0), new Cell(1, 1));
    assertThat(blocked(new Point(1, 3), new Point(3, 1), diagonal)).isTrue();
    assertThat(blocked(new Point(1, 2), new Point(3, 2), diagonal)).isTrue();
    assertThat(blocked(new Point(1, 3), new Point(2, 2), diagonal)).isFalse();
  }

  @Test
  void lineOfSightIsSymmetricAndIgnoresTheViewersAndTargetsCells() {
    var viewer = space(0, 0);
    var target = space(4, 0);
    Lattice.Cells pillar = (x, y) -> x == 2 && y == 0;
    assertThat(LineOfSight.exists(viewer, target, pillar, false)).isTrue();
    assertThat(LineOfSight.exists(target, viewer, pillar, false)).isTrue();
    assertThat(LineOfSight.exists(viewer, target, pillar, true)).isFalse();
    assertThat(LineOfSight.exists(viewer, target, (x, y) -> x == 0 || x == 4, true)).isTrue();
    assertThat(blocked(new Point(1, 1), new Point(399, 399), Set.of(new Cell(198, 198)))).isTrue();
  }

  @Test
  void theWorkedExampleUsesHalfCoverFromCornersAndTotalCoverFromCenters() {
    var attacker = space(0, 0);
    var target = space(4, 0);
    CoverCalculator.CellCover pillar = (x, y) -> x == 2 && y == 0 ? Cover.TOTAL : Cover.NONE;
    assertThat(CoverCalculator.between(attacker, target, pillar, List.of(), false))
        .isEqualTo(Cover.HALF);
    assertThat(CoverCalculator.between(attacker, target, pillar, List.of(), true))
        .isEqualTo(Cover.TOTAL);
    assertThat(CoverCalculator.assess(attacker, target, pillar, List.of(), false))
        .isEqualTo(
            new CoverCalculator.Assessment(Cover.HALF, CoverCalculator.Source.SOLID_TERRAIN));
  }

  @Test
  void coverFromACreatureAndAPortcullisUsesTheMostProtectiveDegree() {
    var attacker = space(0, 0);
    var target = space(4, 0);
    var standingBetween = List.of(space(1, 0), attacker, target);
    assertThat(
            CoverCalculator.between(attacker, target, (x, y) -> Cover.NONE, standingBetween, false))
        .isEqualTo(Cover.HALF);
    assertThat(
            CoverCalculator.between(
                attacker,
                target,
                (x, y) -> x == 2 && y == 0 ? Cover.THREE_QUARTERS : Cover.NONE,
                standingBetween,
                false))
        .isEqualTo(Cover.THREE_QUARTERS);
    assertThat(
            CoverCalculator.assess(attacker, target, (x, y) -> Cover.NONE, standingBetween, false))
        .isEqualTo(new CoverCalculator.Assessment(Cover.HALF, CoverCalculator.Source.CREATURE));
    assertThat(
            CoverCalculator.between(
                attacker, target, (x, y) -> Cover.NONE, List.of(space(0, 1)), false))
        .isEqualTo(Cover.NONE);
  }

  @Test
  void aSolidWallCanBlockAllAreaLinesWhileAnOpenCornerLeavesLineOfEffect() {
    var origin = new Point(0, 2);
    var target = new Cell(4, 0);
    assertThat(
            CoverCalculator.lineOfEffect(
                origin, target, (x, y) -> x == 2 && y >= -1 && y <= 2 ? Cover.TOTAL : Cover.NONE))
        .isFalse();
    assertThat(
            CoverCalculator.lineOfEffect(
                origin, target, (x, y) -> x == 2 && y == 0 ? Cover.TOTAL : Cover.NONE))
        .isTrue();
  }

  @Test
  void latticeWalkMatchesAnIndependentSmallMapReference() {
    var random = new SeededRandom(83);
    for (int sample = 0; sample < 2000; sample++) {
      var walls = new HashSet<Cell>();
      for (int row = 0; row < 4; row++)
        for (int column = 0; column < 4; column++)
          if (random.nextInt(3) == 0) walls.add(new Cell(column, row));
      var first = new Point(random.nextInt(9), random.nextInt(9));
      var second = new Point(random.nextInt(9), random.nextInt(9));
      assertThat(blocked(first, second, walls))
          .as("lattice line %s to %s through %s", first, second, walls)
          .isEqualTo(reference(first, second, walls));
    }
  }

  @Test
  void footprintSightMatchesAnIndependentReferenceInBothDirections() {
    var random = new SeededRandom(83);
    for (int sample = 0; sample < 600; sample++) {
      var viewer =
          new GridSpace(new Cell(random.nextInt(5), random.nextInt(5)), 1 + random.nextInt(3));
      var target =
          new GridSpace(new Cell(random.nextInt(5), random.nextInt(5)), 1 + random.nextInt(3));
      var blockers = new HashSet<Cell>();
      for (int row = 0; row < 7; row++)
        for (int column = 0; column < 7; column++)
          if (random.nextInt(4) == 0) blockers.add(new Cell(column, row));
      // The two footprints may contain blockers in the input but must be ignored.
      blockers.add(viewer.anchor());
      blockers.add(target.anchor());
      var relevant = new HashSet<>(blockers);
      relevant.removeIf(cell -> viewer.contains(cell) || target.contains(cell));
      Lattice.Cells onMap = (column, row) -> blockers.contains(new Cell(column, row));
      var targetCorners = Lattice.corners(target);
      for (boolean centers : List.of(true, false)) {
        boolean expected =
            centers
                ? !reference(Lattice.center(viewer), Lattice.center(target), relevant)
                : Lattice.corners(viewer).stream()
                    .anyMatch(
                        from ->
                            targetCorners.stream().anyMatch(to -> !reference(from, to, relevant)));
        assertThat(LineOfSight.exists(viewer, target, onMap, centers))
            .as("sample %d, centers %s, sight from %s to %s", sample, centers, viewer, target)
            .isEqualTo(expected);
        assertThat(LineOfSight.exists(target, viewer, onMap, centers))
            .as(
                "sample %d, centers %s, reverse sight from %s to %s",
                sample, centers, target, viewer)
            .isEqualTo(expected);
      }
    }
  }

  private static boolean reference(Point first, Point second, Set<Cell> walls) {
    if (first.equals(second)) return false;
    for (Cell wall : walls) {
      double[] x = interval(first.x(), second.x(), 2 * wall.column());
      double[] y = interval(first.y(), second.y(), 2 * wall.row());
      if (Math.max(0, Math.max(x[0], y[0])) < Math.min(1, Math.min(x[1], y[1]))) return true;
      for (Cell other : walls) {
        int columns = other.column() - wall.column();
        int rows = other.row() - wall.row();
        int xEdge = 2 * Math.max(wall.column(), other.column());
        int yEdge = 2 * Math.max(wall.row(), other.row());
        if (Math.abs(columns) == 1
            && rows == 0
            && first.x() == xEdge
            && second.x() == xEdge
            && overlaps(first.y(), second.y(), 2 * wall.row())) return true;
        if (columns == 0
            && Math.abs(rows) == 1
            && first.y() == yEdge
            && second.y() == yEdge
            && overlaps(first.x(), second.x(), 2 * wall.column())) return true;
        if (Math.abs(columns) == 1
            && Math.abs(rows) == 1
            && (second.x() - first.x()) * (yEdge - first.y())
                == (second.y() - first.y()) * (xEdge - first.x())
            && ((first.x() - xEdge) * (second.x() - xEdge)
                    + (first.y() - yEdge) * (second.y() - yEdge))
                < 0) return true;
      }
    }
    return false;
  }

  private static double[] interval(int first, int second, int edge) {
    if (first == second)
      return first > edge && first < edge + 2 ? new double[] {0, 1} : new double[] {1, 0};
    double near = (double) (edge - first) / (second - first);
    double far = (double) (edge + 2 - first) / (second - first);
    return new double[] {Math.min(near, far), Math.max(near, far)};
  }

  private static boolean overlaps(int first, int second, int edge) {
    return Math.max(Math.min(first, second), edge) < Math.min(Math.max(first, second), edge + 2);
  }

  private static GridSpace space(int column, int row) {
    return new GridSpace(new Cell(column, row), 1);
  }

  private static boolean blocked(Point start, Point end, Set<Cell> walls) {
    var cells = (Lattice.Cells) (x, y) -> walls.contains(new Cell(x, y));
    boolean forward = Lattice.blocked(start, end, cells);
    assertThat(Lattice.blocked(end, start, cells)).isEqualTo(forward);
    return forward;
  }
}
