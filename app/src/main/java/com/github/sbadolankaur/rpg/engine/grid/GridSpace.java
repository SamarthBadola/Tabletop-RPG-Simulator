package com.github.sbadolankaur.rpg.engine.grid;

import com.github.sbadolankaur.rpg.engine.equipment.CreatureSize;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The square footprint of a creature, anchored at its top-left cell. */
public record GridSpace(Cell anchor, int span) {
  public GridSpace {
    Objects.requireNonNull(anchor);
    if (span < 1 || span > 4)
      throw new IllegalArgumentException("A creature fills 1 to 4 cells per side");
  }

  public static int spanOf(CreatureSize size) {
    return switch (size) {
      case TINY, SMALL, MEDIUM -> 1;
      case LARGE -> 2;
      case HUGE -> 3;
      case GARGANTUAN -> 4;
    };
  }

  public int lastColumn() {
    return anchor.column() + span - 1;
  }

  public int lastRow() {
    return anchor.row() + span - 1;
  }

  public boolean contains(Cell cell) {
    return cell.column() >= anchor.column()
        && cell.column() <= lastColumn()
        && cell.row() >= anchor.row()
        && cell.row() <= lastRow();
  }

  public List<Cell> cells() {
    var cells = new ArrayList<Cell>(span * span);
    for (int row = anchor.row(); row <= lastRow(); row++)
      for (int column = anchor.column(); column <= lastColumn(); column++)
        cells.add(new Cell(column, row));
    return List.copyOf(cells);
  }

  /** E-176 counts touching footprints as five feet under every movement metric. */
  public BigDecimal distanceFt(GridSpace other, DistanceMetric metric) {
    int columns = gap(anchor.column(), lastColumn(), other.anchor.column(), other.lastColumn());
    int rows = gap(anchor.row(), lastRow(), other.anchor.row(), other.lastRow());
    if (Math.max(columns, rows) == 1) return BigDecimal.valueOf(DistanceMetric.FEET_PER_SQUARE);
    return BigDecimal.valueOf(
        (long) metric.distance(columns, rows) * DistanceMetric.FEET_PER_SQUARE, 2);
  }

  private static int gap(int start, int end, int otherStart, int otherEnd) {
    return Math.max(0, Math.max(start - otherEnd, otherStart - end));
  }
}
