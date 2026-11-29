package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Corners;
import com.github.sbadolankaur.rpg.engine.grid.geometry.GridGeometry;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * The reference implementation of the contract (spec 6) and the fallback when the C++ service is
 * not available. It must return the same path, cost and expansion count as the service for every
 * request, so the open-set order, the tie rules and the limits are those of the specification.
 *
 * <p>The search state is a cell and the parity of the diagonals already taken. For the metrics
 * other than the alternating one the parity is always 0.
 */
public final class JavaPathfinder {
  private static final int INFINITY = Integer.MAX_VALUE;

  private JavaPathfinder() {}

  /** One entry of the A* open set. */
  private record Node(int f, int g, int y, int x, int parity) {}

  /** Smallest f, then largest g, then smallest y, then smallest x, then smallest parity. */
  private static final Comparator<Node> OPEN_ORDER =
      (a, b) -> {
        if (a.f() != b.f()) return Integer.compare(a.f(), b.f());
        if (a.g() != b.g()) return Integer.compare(b.g(), a.g());
        if (a.y() != b.y()) return Integer.compare(a.y(), b.y());
        if (a.x() != b.x()) return Integer.compare(a.x(), b.x());
        return Integer.compare(a.parity(), b.parity());
      };

  /** A step to a neighbour: where it lands, the parity after it and what it costs. */
  private record Step(int x, int y, int parity, int cost) {}

  private interface StepVisitor {
    void visit(Step step);
  }

  /** A* from the start to the goal (spec 6.1). */
  public static PathResult path(PathRequest request, Limits limits) {
    if (request.goal() == null) throw new IllegalArgumentException("A path request needs a goal");
    var map = request.map();
    var start = request.start();
    var goal = request.goal();
    if (!start.equals(goal)) {
      if (map.blocked(goal.x(), goal.y())) return PathResult.notFound(PathResult.GOAL_BLOCKED, 0);
      if (map.noStop(goal.x(), goal.y())) return PathResult.notFound(PathResult.GOAL_NO_STOP, 0);
    }
    int width = map.width();
    var best = new int[width * map.height() * 2];
    var parent = new int[best.length];
    Arrays.fill(best, INFINITY);
    Arrays.fill(parent, -1);
    var open = new PriorityQueue<Node>(OPEN_ORDER);

    int firstParity = firstParity(request);
    best[state(width, start.x(), start.y(), firstParity)] = 0;
    open.add(
        new Node(
            GridGeometry.heuristic(start.x(), start.y(), goal.x(), goal.y()),
            0,
            start.y(),
            start.x(),
            firstParity));
    long began = limits.nanoClock().getAsLong();
    int expansions = 0;

    while (!open.isEmpty()) {
      var node = open.poll();
      int current = state(width, node.x(), node.y(), node.parity());
      if (node.g() > best[current]) continue;

      expansions++;
      if (node.x() == goal.x() && node.y() == goal.y()) {
        return PathResult.found(trace(parent, current, width), node.g(), expansions);
      }
      if (expansions >= limits.expansionCap()) {
        return PathResult.notFound(PathResult.EXPANSION_CAP, expansions);
      }
      if (expansions % Limits.CLOCK_INTERVAL == 0
          && limits.nanoClock().getAsLong() - began > limits.deadlineNanos()) {
        return PathResult.notFound(PathResult.DEADLINE, expansions);
      }
      steps(
          request,
          node.x(),
          node.y(),
          node.parity(),
          step -> {
            int nextCost = node.g() + step.cost();
            if (nextCost > request.budget()) return;
            int next = state(width, step.x(), step.y(), step.parity());
            if (nextCost < best[next]) {
              best[next] = nextCost;
              parent[next] = current;
              open.add(
                  new Node(
                      nextCost + GridGeometry.heuristic(step.x(), step.y(), goal.x(), goal.y()),
                      nextCost,
                      step.y(),
                      step.x(),
                      step.parity()));
            }
          });
    }
    return PathResult.notFound(PathResult.NO_PATH_WITHIN_BUDGET, expansions);
  }

  /**
   * Dijkstra over the same states: the cheapest cost to every cell within the budget (spec 6.2).
   */
  public static ReachResult reach(PathRequest request) {
    var map = request.map();
    int width = map.width();
    int height = map.height();
    var best = new int[width * height * 2];
    Arrays.fill(best, INFINITY);
    var open =
        new PriorityQueue<int[]>(
            (a, b) -> {
              for (int i = 0; i < a.length; i++) {
                if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
              }
              return 0;
            });
    var start = request.start();
    int firstParity = firstParity(request);
    best[state(width, start.x(), start.y(), firstParity)] = 0;
    open.add(new int[] {0, start.y(), start.x(), firstParity});

    while (!open.isEmpty()) {
      var item = open.poll();
      int cost = item[0];
      if (cost > best[state(width, item[2], item[1], item[3])]) continue;
      steps(
          request,
          item[2],
          item[1],
          item[3],
          step -> {
            int nextCost = cost + step.cost();
            if (nextCost > request.budget()) return;
            int next = state(width, step.x(), step.y(), step.parity());
            if (nextCost < best[next]) {
              best[next] = nextCost;
              open.add(new int[] {nextCost, step.y(), step.x(), step.parity()});
            }
          });
    }

    var costs = new int[width * height];
    var stop = new ArrayList<String>();
    for (int y = 0; y < height; y++) {
      var row = new StringBuilder();
      for (int x = 0; x < width; x++) {
        int cell = y * width + x;
        int cheapest = Math.min(best[cell * 2], best[cell * 2 + 1]);
        boolean reached = cheapest != INFINITY;
        costs[cell] = reached ? cheapest : -1;
        boolean isStart = x == start.x() && y == start.y();
        boolean canStop = !map.blocked(x, y) && !map.noStop(x, y);
        row.append(reached && (isStart || canStop) ? '1' : '0');
      }
      stop.add(row.toString());
    }
    return new ReachResult(width, height, costs, stop);
  }

  private static int firstParity(PathRequest request) {
    return request.metric() == Metric.ALTERNATING ? request.parity() : 0;
  }

  private static int state(int width, int x, int y, int parity) {
    return (y * width + x) * 2 + parity;
  }

  private static List<Cell> trace(int[] parent, int last, int width) {
    var cells = new ArrayList<Cell>();
    for (int s = last; s != -1; s = parent[s]) {
      int cell = s / 2;
      cells.add(new Cell(cell % width, cell / width));
    }
    Collections.reverse(cells);
    return cells;
  }

  /** The legal steps out of a state, in the fixed neighbour order (spec 3, 4.2 and 4.3). */
  private static void steps(PathRequest request, int x, int y, int parity, StepVisitor visitor) {
    var map = request.map();
    for (int n = 0; n < GridGeometry.neighbourCount(); n++) {
      int dx = GridGeometry.dx(n);
      int dy = GridGeometry.dy(n);
      int nx = x + dx;
      int ny = y + dy;
      if (!map.inside(nx, ny) || map.blocked(nx, ny)) continue;
      boolean diagonal = GridGeometry.diagonal(n);
      if (diagonal
          && request.corners() == Corners.FORBID_IF_BLOCKED
          && (map.blocked(x + dx, y) || map.blocked(x, y + dy))) {
        continue;
      }
      int base = request.metric().baseCost(diagonal, parity);
      visitor.visit(
          new Step(
              nx,
              ny,
              request.metric().nextParity(diagonal, parity),
              base * map.multiplier(nx, ny)));
    }
  }
}
