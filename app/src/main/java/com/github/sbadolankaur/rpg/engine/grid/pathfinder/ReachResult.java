package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import java.util.List;

/**
 * The answer to a reach request (spec 5.4).
 *
 * @param costs row-major cheapest costs, or -1 for a cell that cannot be reached within the budget
 * @param stop one string per row, 1 for a reachable cell where the creature may stop
 */
public record ReachResult(int width, int height, int[] costs, List<String> stop) {
  public ReachResult {
    costs = costs.clone();
    stop = List.copyOf(stop);
  }

  @Override
  public int[] costs() {
    return costs.clone();
  }

  public int cost(int x, int y) {
    return costs[y * width + x];
  }
}
