package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.List;

/** The answer to a path request (spec 5.3 and 5.5). */
public record PathResult(boolean found, List<Cell> path, int cost, int expansions, String reason) {
  public static final String NO_PATH_WITHIN_BUDGET = "NO_PATH_WITHIN_BUDGET";
  public static final String GOAL_BLOCKED = "GOAL_BLOCKED";
  public static final String GOAL_NO_STOP = "GOAL_NO_STOP";
  public static final String EXPANSION_CAP = "EXPANSION_CAP";
  public static final String DEADLINE = "DEADLINE";

  public PathResult {
    path = List.copyOf(path);
  }

  static PathResult found(List<Cell> path, int cost, int expansions) {
    return new PathResult(true, path, cost, expansions, null);
  }

  static PathResult notFound(String reason, int expansions) {
    return new PathResult(false, List.of(), 0, expansions, reason);
  }
}
