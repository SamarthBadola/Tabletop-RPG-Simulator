package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Corners;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.PathRequest;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.PathResult;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * Plans one move on a map (Architecture 4.3): the cost map of the mover, a path from the finder,
 * the engine's own check of that path, and the creatures whose reach the path leaves. The finder is
 * a parameter, so the same code runs with the Java pathfinder, the C++ client or a test double.
 */
public final class MovePlanner {
  /** The reason when the finder returned a path that the engine does not accept. */
  public static final String INVALID_PATH = "INVALID_PATH";

  private MovePlanner() {}

  /**
   * @param ok whether there is a path the engine accepts
   * @param path the cells from the start to the destination, empty when not ok
   * @param cost the cost of the path in the units of the metric
   * @param leavesReachOf the creatures whose reach the path leaves, for the opportunity window
   * @param reason the finder's reason or INVALID_PATH when not ok, otherwise null
   */
  public record Plan(
      boolean ok, List<Cell> path, int cost, List<UUID> leavesReachOf, String reason) {
    public Plan {
      path = List.copyOf(path);
      leavesReachOf = List.copyOf(leavesReachOf);
    }
  }

  public static Plan plan(
      GridMap terrain,
      Mover mover,
      List<Occupant> occupants,
      List<Threat> threats,
      Metric metric,
      Corners corners,
      Cell start,
      Cell destination,
      int budget,
      Function<PathRequest, PathResult> finder) {
    var costMap = CostMapBuilder.build(terrain, mover, occupants);
    var request = new PathRequest(costMap, metric, corners, 0, start, destination, budget);
    var found = finder.apply(request);
    if (!found.found()) return refused(found.reason());
    var verdict = PathValidator.validate(request, found.path());
    if (!verdict.valid()) return refused(INVALID_PATH);
    var leaves = ReachGeometry.leaves(metric, mover.size(), found.path(), threats);
    return new Plan(true, found.path(), verdict.cost(), leaves, null);
  }

  private static Plan refused(String reason) {
    return new Plan(false, List.of(), 0, List.of(), reason);
  }
}
