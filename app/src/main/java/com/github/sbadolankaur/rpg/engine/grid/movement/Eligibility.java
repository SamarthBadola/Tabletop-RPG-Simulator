package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import java.util.ArrayList;
import java.util.List;

/**
 * The eligible squares of a creature (G-18). A square is eligible when the whole footprint lies on
 * the map, none of its squares is an obstacle and none is occupied. Difficult terrain is eligible.
 */
public final class Eligibility {
  private Eligibility() {}

  /** Whether the footprint of the given size at the anchor is eligible. */
  public static boolean eligible(
      GridMap terrain, CreatureSize size, Cell anchor, List<Occupant> occupants) {
    int side = size.footprint();
    for (int dy = 0; dy < side; dy++) {
      for (int dx = 0; dx < side; dx++) {
        int x = anchor.x() + dx;
        int y = anchor.y() + dy;
        if (!terrain.inside(x, y) || terrain.blocked(x, y)) return false;
        for (var occupant : occupants) {
          if (occupant.covers(x, y)) return false;
        }
      }
    }
    return true;
  }

  /** Every eligible anchor, in row-major order. */
  public static List<Cell> anchors(GridMap terrain, CreatureSize size, List<Occupant> occupants) {
    var found = new ArrayList<Cell>();
    for (int y = 0; y < terrain.height(); y++) {
      for (int x = 0; x < terrain.width(); x++) {
        var anchor = new Cell(x, y);
        if (eligible(terrain, size, anchor, occupants)) found.add(anchor);
      }
    }
    return found;
  }
}
