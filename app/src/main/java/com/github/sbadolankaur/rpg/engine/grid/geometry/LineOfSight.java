package com.github.sbadolankaur.rpg.engine.grid.geometry;

import com.github.sbadolankaur.rpg.engine.grid.GridSpace;

/** Line of sight through solid sight blockers and heavy obscurement (RS-ENV-021). */
public final class LineOfSight {
  private LineOfSight() {}

  public static boolean exists(
      GridSpace viewer, GridSpace target, Lattice.Cells blocksSight, boolean centers) {
    var blockers = Lattice.except(blocksSight, viewer, target);
    if (centers) return !Lattice.blocked(Lattice.center(viewer), Lattice.center(target), blockers);
    var targetCorners = Lattice.corners(target);
    for (var start : Lattice.corners(viewer))
      for (var end : targetCorners) if (!Lattice.blocked(start, end, blockers)) return true;
    return false;
  }
}
