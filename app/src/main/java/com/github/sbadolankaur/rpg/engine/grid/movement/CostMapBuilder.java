package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import java.util.ArrayList;
import java.util.List;

/**
 * The cost map of one mover (spec 8, G-3). Each cell of the result is an anchor, the top-left
 * square of the mover's footprint. It is blocked when the footprint leaves the map. When the
 * footprint meets a wall or a hostile creature that blocks it, the creature squeezes (RS-MOV-009)
 * with the footprint of one size smaller, and the cell is blocked only if that does not fit either.
 * Otherwise the multiplier is 1 plus one extra each for difficult terrain or another creature's
 * space (counted once, RS-MOV-004), crawling and squeezing (E-16). A space that is passed through
 * but not ended in is in noStop (RS-MOV-006).
 */
public final class CostMapBuilder {
  private CostMapBuilder() {}

  /**
   * @param terrain the saved map: 0 is a wall, 1 is open, 2 or more is difficult
   * @param others every other creature on the map, hostile to the mover or not
   */
  public static GridMap build(GridMap terrain, Mover mover, List<Occupant> others) {
    int width = terrain.width();
    int height = terrain.height();
    var occupied = new boolean[width * height];
    var blocking = new boolean[width * height];
    var staying = new boolean[width * height];
    for (var other : others) {
      if (other.id().equals(mover.id())) continue;
      boolean shares = mover.swarm() || other.swarm();
      boolean blocks = other.hostile() && other.size().gap(mover.size()) < 2 && !shares;
      for (int y = other.anchor().y(); y < other.anchor().y() + other.size().footprint(); y++) {
        for (int x = other.anchor().x(); x < other.anchor().x() + other.size().footprint(); x++) {
          if (!terrain.inside(x, y)) continue;
          occupied[y * width + x] = true;
          if (blocks) blocking[y * width + x] = true;
          if (!shares) staying[y * width + x] = true;
        }
      }
    }
    var rows = new ArrayList<String>();
    var noStop = new ArrayList<Cell>();
    for (int y = 0; y < height; y++) {
      var row = new StringBuilder();
      for (int x = 0; x < width; x++) {
        var spot = spot(terrain, mover, x, y, occupied, blocking, staying);
        row.append(spot.digit());
        if (spot.digit() != '0' && spot.noStop()) noStop.add(new Cell(x, y));
      }
      rows.add(row.toString());
    }
    return GridMap.of(width, height, rows, noStop);
  }

  private record Spot(char digit, boolean noStop) {}

  private static Spot spot(
      GridMap terrain,
      Mover mover,
      int x,
      int y,
      boolean[] occupied,
      boolean[] blocking,
      boolean[] staying) {
    int side = mover.size().footprint();
    if (x + side > terrain.width() || y + side > terrain.height()) return new Spot('0', false);
    var fitted = measure(terrain, x, y, side, occupied, blocking, staying);
    boolean squeezing = false;
    if (fitted == null) {
      var smaller = mover.size().smaller();
      if (smaller != null && smaller.footprint() < side) {
        fitted = measure(terrain, x, y, smaller.footprint(), occupied, blocking, staying);
        squeezing = fitted != null;
      }
    }
    if (fitted == null) return new Spot('0', false);
    int multiplier = fitted.base() + (mover.crawling() ? 1 : 0) + (squeezing ? 1 : 0);
    return new Spot((char) ('0' + Math.min(9, multiplier)), fitted.noStop());
  }

  private record Fit(int base, boolean noStop) {}

  /** The footprint at an anchor, or null when it leaves the map or meets a wall or a blocker. */
  private static Fit measure(
      GridMap terrain,
      int x,
      int y,
      int side,
      boolean[] occupied,
      boolean[] blocking,
      boolean[] staying) {
    int highest = 1;
    boolean crowded = false;
    boolean noStop = false;
    for (int dy = 0; dy < side; dy++) {
      for (int dx = 0; dx < side; dx++) {
        int cx = x + dx;
        int cy = y + dy;
        if (!terrain.inside(cx, cy) || terrain.blocked(cx, cy)) return null;
        int cell = cy * terrain.width() + cx;
        if (blocking[cell]) return null;
        highest = Math.max(highest, terrain.multiplier(cx, cy));
        crowded |= occupied[cell];
        noStop |= staying[cell];
      }
    }
    return new Fit(Math.max(highest, crowded ? 2 : 1), noStop);
  }
}
