package com.github.sbadolankaur.rpg.engine.grid.geometry;

import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice.Point;
import java.util.Collection;
import java.util.List;

/** Official grid variant for solid, partial, and creature cover (RS-ENV-022 to 026). */
public final class CoverCalculator {
  private CoverCalculator() {}

  @FunctionalInterface
  public interface CellCover {
    Cover cover(int column, int row);
  }

  public static Cover between(
      GridSpace attacker,
      GridSpace target,
      CellCover cover,
      Collection<GridSpace> others,
      boolean centers) {
    var center = Lattice.center(attacker);
    var origins = centers ? List.of(center) : Lattice.corners(attacker);
    return calculate(origins, center, attacker, target, cover, others, centers);
  }

  public static Cover fromOrigin(
      Point origin, GridSpace target, CellCover cover, Collection<GridSpace> others) {
    return calculate(List.of(origin), origin, null, target, cover, others, false);
  }

  public static boolean lineOfEffect(Point origin, Cell target, CellCover cover) {
    var blockers =
        Lattice.except((x, y) -> cover.cover(x, y) == Cover.TOTAL, null, new GridSpace(target, 1));
    return Lattice.corners(target).stream()
        .anyMatch(end -> !Lattice.blocked(origin, end, blockers));
  }

  private static Cover calculate(
      List<Point> origins,
      Point center,
      GridSpace attacker,
      GridSpace target,
      CellCover cover,
      Collection<GridSpace> others,
      boolean centers) {
    var end = Lattice.center(target);
    var walls = Lattice.except((x, y) -> cover.cover(x, y) == Cover.TOTAL, attacker, target);
    var solid =
        centers
            ? (Lattice.blocked(center, end, walls) ? Cover.TOTAL : Cover.NONE)
            : solidCover(origins, target, walls);
    if (solid == Cover.TOTAL) return solid;

    for (Cover degree : List.of(Cover.THREE_QUARTERS, Cover.HALF)) {
      if (solid.ordinal() >= degree.ordinal()) return solid;
      var partial = Lattice.except((x, y) -> cover.cover(x, y) == degree, attacker, target);
      if (Lattice.crossesInterior(center, end, partial)) return degree;
    }
    var occupied =
        Lattice.except(
            (x, y) -> others.stream().anyMatch(space -> space.contains(new Cell(x, y))),
            attacker,
            target);
    return Lattice.crossesInterior(center, end, occupied) ? Cover.HALF : solid;
  }

  private static Cover solidCover(List<Point> starts, GridSpace target, Lattice.Cells walls) {
    int leastBlocked = 4;
    var squares = target.cells();
    for (var start : starts) {
      for (var square : squares) {
        int blocked = 0;
        for (var end : Lattice.corners(square)) {
          if (Lattice.blocked(start, end, walls)) blocked++;
        }
        if (blocked == 0) return Cover.NONE;
        leastBlocked = Math.min(leastBlocked, blocked);
      }
    }
    return switch (leastBlocked) {
      case 1, 2 -> Cover.HALF;
      case 3 -> Cover.THREE_QUARTERS;
      default -> Cover.TOTAL;
    };
  }
}
