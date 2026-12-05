package com.github.sbadolankaur.rpg.engine.grid;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.util.ArrayList;
import java.util.List;

/** Straight-line movement for a trap that ignores creatures and movement surcharges. */
public final class TrapMovement {
  private TrapMovement() {}

  public record Direction(int column, int row) {
    public Direction {
      if (column < -1 || column > 1 || row < -1 || row > 1 || column == 0 && row == 0)
        throw new IllegalArgumentException("A trap moves in one of eight directions");
    }
  }

  public record Step(Cell from, Cell to) {
    public boolean contacts(int span, GridSpace creature) {
      return overlaps(to, span, creature) && !overlaps(from, span, creature);
    }
  }

  public record Turn(Cell destination, List<Step> steps, boolean finished) {
    public Turn {
      steps = List.copyOf(steps);
    }
  }

  public static Direction direction(Cell origin, Cell aim) {
    int x = aim.column() - origin.column();
    int y = aim.row() - origin.row();
    if (x != 0 && y != 0 && Math.abs(x) != Math.abs(y))
      throw new IllegalArgumentException("Direction must share a row, column or diagonal");
    return new Direction(Integer.signum(x), Integer.signum(y));
  }

  public static boolean fits(Cell position, int span, int columns, int rows) {
    return position.column() >= 0
        && position.row() >= 0
        && position.column() <= columns - span
        && position.row() <= rows - span;
  }

  public static Turn turn(
      CostGrid terrain,
      Cell start,
      int span,
      Direction direction,
      int speedFt,
      DistanceMetric metric,
      boolean allowCorners) {
    var steps = new ArrayList<Step>();
    long remaining = (long) speedFt * DistanceMetric.COST_PER_FOOT;
    boolean diagonal = direction.column() != 0 && direction.row() != 0;
    Cell current = start;
    int parity = 0;
    int cost = metric.stepCost(diagonal, parity);
    while (cost <= remaining) {
      var next = new Cell(current.column() + direction.column(), current.row() + direction.row());
      if (!clear(terrain, next, span)
          || diagonal
              && !allowCorners
              && (!clear(terrain, new Cell(current.column(), next.row()), span)
                  || !clear(terrain, new Cell(next.column(), current.row()), span))) {
        return new Turn(current, steps, true);
      }
      steps.add(new Step(current, next));
      current = next;
      remaining -= cost;
      parity = metric.nextParity(diagonal, parity);
      cost = metric.stepCost(diagonal, parity);
    }
    return new Turn(current, steps, steps.isEmpty());
  }

  private static boolean overlaps(Cell anchor, int span, GridSpace other) {
    return anchor.column() <= other.lastColumn()
        && other.anchor().column() < anchor.column() + span
        && anchor.row() <= other.lastRow()
        && other.anchor().row() < anchor.row() + span;
  }

  private static boolean clear(CostGrid terrain, Cell anchor, int span) {
    if (!fits(anchor, span, terrain.width(), terrain.height())) return false;
    for (int row = anchor.row(); row < anchor.row() + span; row++)
      for (int column = anchor.column(); column < anchor.column() + span; column++)
        if (terrain.multiplier(column, row) == 0) return false;
    return true;
  }
}
