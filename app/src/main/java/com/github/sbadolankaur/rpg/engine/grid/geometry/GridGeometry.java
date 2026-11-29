package com.github.sbadolankaur.rpg.engine.grid.geometry;

/** The square grid with eight neighbours (spec 3 and 4.4). */
public final class GridGeometry {
  /** The fixed neighbour order, used for determinism: N, E, S, W, NE, SE, SW, NW. */
  private static final int[][] NEIGHBOURS = {
    {0, -1}, {1, 0}, {0, 1}, {-1, 0}, {1, -1}, {1, 1}, {-1, 1}, {-1, -1}
  };

  private GridGeometry() {}

  public static int neighbourCount() {
    return NEIGHBOURS.length;
  }

  public static int dx(int neighbour) {
    return NEIGHBOURS[neighbour][0];
  }

  public static int dy(int neighbour) {
    return NEIGHBOURS[neighbour][1];
  }

  public static boolean diagonal(int neighbour) {
    return NEIGHBOURS[neighbour][0] != 0 && NEIGHBOURS[neighbour][1] != 0;
  }

  /**
   * The heuristic of every metric: 100 for each step of the larger axis. It never overestimates.
   */
  public static int heuristic(int x, int y, int goalX, int goalY) {
    return Metric.ORTHOGONAL * Math.max(Math.abs(goalX - x), Math.abs(goalY - y));
  }
}
