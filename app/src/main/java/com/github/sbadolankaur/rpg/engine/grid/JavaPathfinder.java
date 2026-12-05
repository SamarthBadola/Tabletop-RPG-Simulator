package com.github.sbadolankaur.rpg.engine.grid;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Deterministic A* paths and Dijkstra reach for the shared Grid and Pathfinder contract. */
public final class JavaPathfinder {
  public static final int MAX_BUDGET = 10_000_000;
  private static final int EXPANSION_CAP = 100_000;
  private static final int DEADLINE_CHECK_INTERVAL = 1024;
  private static final StepRule UNRESTRICTED_STEPS = (from, to) -> true;
  private static final int[] COLUMNS = {0, 1, 0, -1, 1, 1, -1, -1};
  private static final int[] ROWS = {-1, 0, 1, 0, -1, 1, 1, -1};
  private static final Comparator<Node> ORDER =
      Comparator.comparingInt(Node::priority)
          .thenComparing(Comparator.comparingInt(Node::cost).reversed())
          .thenComparingInt(node -> node.cell().row())
          .thenComparingInt(node -> node.cell().column())
          .thenComparingInt(Node::parity);

  private JavaPathfinder() {}

  public record Query(
      CostGrid grid,
      Cell start,
      DistanceMetric metric,
      boolean allowCorners,
      int parity,
      int budget,
      Set<Cell> noStop,
      CostGrid cornerTerrain,
      StepRule stepRule) {
    public Query(
        CostGrid grid,
        Cell start,
        DistanceMetric metric,
        boolean allowCorners,
        int parity,
        int budget,
        Set<Cell> noStop,
        CostGrid cornerTerrain) {
      this(
          grid,
          start,
          metric,
          allowCorners,
          parity,
          budget,
          noStop,
          cornerTerrain,
          UNRESTRICTED_STEPS);
    }

    /** For shared contract requests, the one supplied grid also supplies the wall costs. */
    public Query(
        CostGrid grid,
        Cell start,
        DistanceMetric metric,
        boolean allowCorners,
        int parity,
        int budget,
        Set<Cell> noStop) {
      this(grid, start, metric, allowCorners, parity, budget, noStop, grid);
    }

    public Query {
      Objects.requireNonNull(grid);
      Objects.requireNonNull(start);
      Objects.requireNonNull(metric);
      Objects.requireNonNull(cornerTerrain);
      Objects.requireNonNull(stepRule);
      noStop = Set.copyOf(noStop);
      if (!grid.contains(start) || parity < 0 || parity > 1 || budget < 0 || budget > MAX_BUDGET)
        throw new IllegalArgumentException(
            "Start, parity or budget is outside the pathfinder limits");
      if (grid.width() != cornerTerrain.width() || grid.height() != cornerTerrain.height())
        throw new IllegalArgumentException(
            "The corner terrain must share the path grid dimensions");
      if (noStop.size() > 10_000
          || noStop.stream().anyMatch(cell -> !grid.contains(cell) || grid.multiplier(cell) == 0))
        throw new IllegalArgumentException("Invalid no-stop cells");
      if (metric != DistanceMetric.ALTERNATING) parity = 0;
    }

    public boolean supportsSharedContract() {
      if (stepRule != UNRESTRICTED_STEPS) return false;
      if (allowCorners || grid.equals(cornerTerrain)) return true;
      for (int row = 0; row < grid.height(); row++) {
        for (int column = 0; column < grid.width(); column++) {
          if ((grid.multiplier(column, row) == 0) != (cornerTerrain.multiplier(column, row) == 0))
            return false;
        }
      }
      return true;
    }

    public Query withBudget(int nextBudget) {
      return new Query(
          grid, start, metric, allowCorners, parity, nextBudget, noStop, cornerTerrain, stepRule);
    }

    public Query withStepRule(StepRule rule) {
      return new Query(
          grid, start, metric, allowCorners, parity, budget, noStop, cornerTerrain, rule);
    }
  }

  @FunctionalInterface
  public interface StepRule {
    boolean permits(Cell from, Cell to);
  }

  public enum Reason {
    NO_PATH_WITHIN_BUDGET,
    GOAL_BLOCKED,
    GOAL_NO_STOP,
    EXPANSION_CAP,
    DEADLINE
  }

  public record PathResult(List<Cell> path, int cost, int expansions, Reason reason) {
    public PathResult {
      path = List.copyOf(path);
    }

    public boolean found() {
      return reason == null;
    }
  }

  public record ReachResult(int width, int height, List<Integer> costs, List<String> stop) {
    public ReachResult {
      costs = List.copyOf(costs);
      stop = List.copyOf(stop);
    }
  }

  public record Crossing(int cost, int parity) {}

  public static PathResult findPath(Query query, Cell goal) {
    return findPath(query, goal, EXPANSION_CAP, () -> false);
  }

  static PathResult findPath(Query query, Cell goal, int cap, BooleanSupplier deadline) {
    if (!query.grid().contains(goal))
      throw new IllegalArgumentException("Goal is outside the grid");
    if (!query.start().equals(goal)) {
      if (query.grid().multiplier(goal) == 0) return failure(0, Reason.GOAL_BLOCKED);
      if (query.noStop().contains(goal)) return failure(0, Reason.GOAL_NO_STOP);
    }

    var search = new Search(query, goal);
    var outcome = search.run(cap, deadline);
    if (outcome.reason() != null) return failure(outcome.expansions(), outcome.reason());
    var node = outcome.goal();
    var path = new ArrayList<Cell>();
    for (int state = search.index(node.cell(), node.parity());
        state >= 0;
        state = search.parent[state]) {
      int cell = state / 2;
      path.add(new Cell(cell % query.grid().width(), cell / query.grid().width()));
    }
    Collections.reverse(path);
    return new PathResult(path, node.cost(), outcome.expansions(), null);
  }

  public static ReachResult reach(Query query) {
    var search = new Search(query, null);
    search.run(EXPANSION_CAP, () -> false);
    int width = query.grid().width();
    int height = query.grid().height();
    var costs = new ArrayList<Integer>(width * height);
    var stop = new ArrayList<String>(height);
    for (int row = 0; row < height; row++) {
      var line = new StringBuilder(width);
      for (int column = 0; column < width; column++) {
        var cell = new Cell(column, row);
        int offset = search.index(cell, 0);
        int cheapest = Math.min(search.best[offset], search.best[offset + 1]);
        boolean reachable = cheapest != Integer.MAX_VALUE;
        costs.add(reachable ? cheapest : -1);
        boolean canStop =
            cell.equals(query.start())
                || (query.grid().multiplier(cell) > 0 && !query.noStop().contains(cell));
        line.append(reachable && canStop ? '1' : '0');
      }
      stop.add(line.toString());
    }
    return new ReachResult(width, height, costs, stop);
  }

  /** Recompute every step from the current query, including ending eligibility and exact parity. */
  public static Crossing validate(Query query, List<Cell> path) {
    if (path.isEmpty()
        || !query.start().equals(path.getFirst())
        || (path.size() > 1 && query.noStop().contains(path.getLast())))
      throw new IllegalArgumentException("Invalid path start or destination");
    int cost = 0;
    int parity = query.parity();
    for (int i = 1; i < path.size(); i++) {
      var previous = path.get(i - 1);
      var next = path.get(i);
      if (!query.grid().contains(next))
        throw new IllegalArgumentException("Path visits a cell outside the grid");
      int dx = Math.abs(next.column() - previous.column());
      int dy = Math.abs(next.row() - previous.row());
      if (dx > 1 || dy > 1 || dx + dy == 0 || !canEnter(query, previous, next))
        throw new IllegalArgumentException("Path contains an illegal step");
      boolean diagonal = dx == 1 && dy == 1;
      cost += query.metric().stepCost(diagonal, parity) * query.grid().multiplier(next);
      if (cost > query.budget())
        throw new IllegalArgumentException("Path exceeds the movement budget");
      parity = query.metric().nextParity(diagonal, parity);
    }
    return new Crossing(cost, parity);
  }

  private static boolean canEnter(Query query, Cell from, Cell to) {
    return query.grid().multiplier(to) > 0
        && (query.allowCorners()
            || from.column() == to.column()
            || from.row() == to.row()
            || (query.cornerTerrain().multiplier(to.column(), from.row()) > 0
                && query.cornerTerrain().multiplier(from.column(), to.row()) > 0))
        && query.stepRule().permits(from, to);
  }

  private static PathResult failure(int expansions, Reason reason) {
    return new PathResult(List.of(), 0, expansions, reason);
  }

  private record Node(Cell cell, int parity, int cost, int priority) {}

  private record Outcome(Node goal, int expansions, Reason reason) {}

  private static final class Search {
    private final Query query;
    private final Cell goal;
    private final int[] best;
    private final int[] parent;
    private final PriorityQueue<Node> open = new PriorityQueue<>(ORDER);

    private Search(Query query, Cell goal) {
      this.query = query;
      this.goal = goal;
      int states = query.grid().width() * query.grid().height() * 2;
      best = new int[states];
      Arrays.fill(best, Integer.MAX_VALUE);
      parent = new int[goal == null ? 0 : states];
      Arrays.fill(parent, -1);
      best[index(query.start(), query.parity())] = 0;
      open.add(new Node(query.start(), query.parity(), 0, heuristic(query.start())));
    }

    private int index(Cell cell, int parity) {
      return (cell.row() * query.grid().width() + cell.column()) * 2 + parity;
    }

    private int heuristic(Cell cell) {
      return goal == null
          ? 0
          : DistanceMetric.COST_PER_SQUARE
              * Math.max(
                  Math.abs(cell.column() - goal.column()), Math.abs(cell.row() - goal.row()));
    }

    private Outcome run(int cap, BooleanSupplier deadline) {
      int expansions = 0;
      while (!open.isEmpty()) {
        var node = open.remove();
        int state = index(node.cell(), node.parity());
        if (node.cost() > best[state]) continue;
        expansions++;
        if (node.cell().equals(goal)) return new Outcome(node, expansions, null);
        if (expansions >= cap) return new Outcome(null, expansions, Reason.EXPANSION_CAP);
        if (expansions % DEADLINE_CHECK_INTERVAL == 0 && deadline.getAsBoolean())
          return new Outcome(null, expansions, Reason.DEADLINE);
        expand(node, state);
      }
      return new Outcome(null, expansions, Reason.NO_PATH_WITHIN_BUDGET);
    }

    private void expand(Node node, int state) {
      for (int direction = 0; direction < COLUMNS.length; direction++) {
        int dx = COLUMNS[direction];
        int dy = ROWS[direction];
        var next = new Cell(node.cell().column() + dx, node.cell().row() + dy);
        if (!query.grid().contains(next) || !canEnter(query, node.cell(), next)) continue;
        boolean diagonal = dx != 0 && dy != 0;
        int cost =
            node.cost()
                + query.metric().stepCost(diagonal, node.parity()) * query.grid().multiplier(next);
        int parity = query.metric().nextParity(diagonal, node.parity());
        int nextState = index(next, parity);
        if (cost > query.budget() || cost >= best[nextState]) continue;
        best[nextState] = cost;
        if (goal != null) parent[nextState] = state;
        open.add(new Node(next, parity, cost, cost + heuristic(next)));
      }
    }
  }
}
