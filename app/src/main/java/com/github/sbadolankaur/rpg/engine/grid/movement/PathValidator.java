package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Corners;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.PathRequest;
import java.util.List;

/**
 * The engine never trusts a path, not even its own (spec 8). It checks that the path starts at the
 * start, is continuous, stays inside the grid, never enters a blocked cell, never cuts a blocked
 * corner when the rule forbids it, costs no more than the budget and ends on a cell where the
 * creature may stop.
 */
public final class PathValidator {
  public static final String EMPTY = "EMPTY";
  public static final String WRONG_START = "WRONG_START";
  public static final String WRONG_GOAL = "WRONG_GOAL";
  public static final String OUTSIDE_THE_GRID = "OUTSIDE_THE_GRID";
  public static final String NOT_CONTINUOUS = "NOT_CONTINUOUS";
  public static final String BLOCKED_CELL = "BLOCKED_CELL";
  public static final String CUT_CORNER = "CUT_CORNER";
  public static final String OVER_BUDGET = "OVER_BUDGET";
  public static final String CANNOT_STOP = "CANNOT_STOP";

  private PathValidator() {}

  /** The verdict: valid with the cost of the path, or the reason it is not. */
  public record Verdict(boolean valid, int cost, String reason) {}

  public static Verdict validate(PathRequest request, List<Cell> path) {
    if (path.isEmpty()) return invalid(EMPTY);
    var map = request.map();
    if (!path.getFirst().equals(request.start())) return invalid(WRONG_START);
    for (var cell : path) {
      if (!map.inside(cell.x(), cell.y())) return invalid(OUTSIDE_THE_GRID);
    }
    int cost = 0;
    int parity = request.metric() == Metric.ALTERNATING ? request.parity() : 0;
    for (int i = 1; i < path.size(); i++) {
      var from = path.get(i - 1);
      var to = path.get(i);
      int dx = to.x() - from.x();
      int dy = to.y() - from.y();
      if (Math.abs(dx) > 1 || Math.abs(dy) > 1 || dx == 0 && dy == 0) {
        return invalid(NOT_CONTINUOUS);
      }
      if (map.blocked(to.x(), to.y())) return invalid(BLOCKED_CELL);
      boolean diagonal = dx != 0 && dy != 0;
      if (diagonal
          && request.corners() == Corners.FORBID_IF_BLOCKED
          && (map.blocked(from.x() + dx, from.y()) || map.blocked(from.x(), from.y() + dy))) {
        return invalid(CUT_CORNER);
      }
      cost += request.metric().baseCost(diagonal, parity) * map.multiplier(to.x(), to.y());
      parity = request.metric().nextParity(diagonal, parity);
      if (cost > request.budget()) return invalid(OVER_BUDGET);
    }
    var last = path.getLast();
    if (request.goal() != null && !last.equals(request.goal())) return invalid(WRONG_GOAL);
    boolean moved = path.size() > 1;
    if (moved && (map.blocked(last.x(), last.y()) || map.noStop(last.x(), last.y()))) {
      return invalid(CANNOT_STOP);
    }
    return new Verdict(true, cost, null);
  }

  private static Verdict invalid(String reason) {
    return new Verdict(false, 0, reason);
  }
}
