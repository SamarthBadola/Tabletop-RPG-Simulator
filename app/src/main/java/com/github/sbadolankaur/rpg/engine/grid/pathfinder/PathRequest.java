package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Corners;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A request to /v1/path or /v1/reach (spec 5.2 to 5.4).
 *
 * @param goal the goal of a path request, or null for a reach request
 * @param parity the diagonals already taken, modulo 2 (only the alternating metric reads it)
 */
public record PathRequest(
    GridMap map, Metric metric, Corners corners, int parity, Cell start, Cell goal, int budget) {
  public static final int MAX_BUDGET = 10_000_000;

  public PathRequest {
    if (parity != 0 && parity != 1) throw new InvalidRequestException("/parity", "parity");
    if (budget < 0 || budget > MAX_BUDGET) throw new InvalidRequestException("/budget", "budget");
    if (!map.inside(start.x(), start.y())) throw new InvalidRequestException("/start", "start");
    if (goal != null && !map.inside(goal.x(), goal.y())) {
      throw new InvalidRequestException("/goal", "goal");
    }
  }

  /**
   * Reads the fields of a request body that has already been parsed into maps, lists and numbers.
   * Defaults are those of the contract. A value that breaks a rule is an InvalidRequestException.
   */
  public static PathRequest parse(Map<String, ?> body, boolean withGoal) {
    if (body.containsKey("geometry") && !"square".equals(body.get("geometry"))) {
      throw new InvalidRequestException("/geometry", "geometry");
    }
    var metric = Metric.ofKey(text(body, "metric", Metric.EQUAL_COST.key()));
    if (metric == null) throw new InvalidRequestException("/metric", "metric");
    var corners = Corners.ofKey(text(body, "corners", Corners.FORBID_IF_BLOCKED.key()));
    if (corners == null) throw new InvalidRequestException("/corners", "corners");
    int width = number(body, "width", 0);
    int height = number(body, "height", 0);
    var rows = new ArrayList<String>();
    if (body.get("cells") instanceof List<?> list) {
      for (var row : list) rows.add(String.valueOf(row));
    }
    var noStop = new ArrayList<Cell>();
    if (body.get("noStop") instanceof List<?> list) {
      for (var cell : list) noStop.add(cell(cell, "/noStop"));
    }
    var map = GridMap.of(width, height, rows, noStop);
    var start = cell(body.get("start"), "/start");
    var goal = withGoal ? cell(body.get("goal"), "/goal") : null;
    return new PathRequest(
        map, metric, corners, number(body, "parity", 0), start, goal, number(body, "budget", -1));
  }

  private static String text(Map<String, ?> body, String key, String fallback) {
    var value = body.get(key);
    return value == null ? fallback : String.valueOf(value);
  }

  private static int number(Map<String, ?> body, String key, int fallback) {
    return body.get(key) instanceof Number value ? value.intValue() : fallback;
  }

  private static Cell cell(Object value, String pointer) {
    if (value instanceof List<?> pair
        && pair.size() == 2
        && pair.get(0) instanceof Number x
        && pair.get(1) instanceof Number y) {
      return new Cell(x.intValue(), y.intValue());
    }
    throw new InvalidRequestException(pointer, "a cell is [x,y]");
  }
}
