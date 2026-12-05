package com.github.sbadolankaur.rpg.engine.grid.geometry;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import java.util.List;

/** Cell interiors and shared boundaries on the doubled integer lattice (RS-ENV-019/020). */
public final class Lattice {
  private Lattice() {}

  public record Point(int x, int y) {}

  @FunctionalInterface
  public interface Cells {
    boolean contains(int column, int row);
  }

  public static Point center(GridSpace space) {
    return new Point(
        2 * space.anchor().column() + space.span(), 2 * space.anchor().row() + space.span());
  }

  public static List<Point> corners(GridSpace space) {
    return corners(space.anchor(), space.span());
  }

  public static List<Point> corners(Cell cell) {
    return corners(cell, 1);
  }

  private static List<Point> corners(Cell cell, int span) {
    int left = 2 * cell.column();
    int top = 2 * cell.row();
    int right = left + 2 * span;
    int bottom = top + 2 * span;
    return List.of(
        new Point(left, top),
        new Point(right, top),
        new Point(right, bottom),
        new Point(left, bottom));
  }

  public static boolean blocked(Point from, Point to, Cells walls) {
    return trace(from, to, walls, true);
  }

  public static boolean crossesInterior(Point from, Point to, Cells cells) {
    return trace(from, to, cells, false);
  }

  static Cells except(Cells cells, GridSpace first, GridSpace second) {
    return (column, row) ->
        cells.contains(column, row)
            && (first == null || !first.contains(new Cell(column, row)))
            && !second.contains(new Cell(column, row));
  }

  private static boolean trace(Point from, Point to, Cells cells, boolean blockSharedBoundary) {
    if (from.equals(to)) return false;
    long dx = Math.abs((long) to.x() - from.x());
    long dy = Math.abs((long) to.y() - from.y());
    if (dy == 0 && even(from.y()))
      return blockSharedBoundary && alongBoundary(from.x(), to.x(), from.y(), cells);
    if (dx == 0 && even(from.x()))
      return blockSharedBoundary
          && alongBoundary(from.y(), to.y(), from.x(), (x, y) -> cells.contains(y, x));

    int stepX = Integer.compare(to.x(), from.x());
    int stepY = Integer.compare(to.y(), from.y());
    int column = (from.x() >> 1) - (stepX < 0 && even(from.x()) ? 1 : 0);
    int row = (from.y() >> 1) - (stepY < 0 && even(from.y()) ? 1 : 0);
    long nextX = Math.abs(2L * (column + (stepX > 0 ? 1 : 0)) - from.x());
    long nextY = Math.abs(2L * (row + (stepY > 0 ? 1 : 0)) - from.y());

    while (true) {
      if (cells.contains(column, row)) return true;
      // Compare the parameters of the next two grid crossings without dividing.
      int order = dx == 0 ? 1 : dy == 0 ? -1 : Long.compare(nextX * dy, nextY * dx);
      boolean crossesColumn = order <= 0;
      boolean crossesRow = order >= 0;
      if ((crossesColumn && nextX >= dx) || (crossesRow && nextY >= dy)) return false;
      if (blockSharedBoundary
          && crossesColumn
          && crossesRow
          && cells.contains(column + stepX, row)
          && cells.contains(column, row + stepY)) return true;
      if (crossesColumn) {
        column += stepX;
        nextX += 2;
      }
      if (crossesRow) {
        row += stepY;
        nextY += 2;
      }
    }
  }

  private static boolean alongBoundary(int from, int to, int boundary, Cells cells) {
    int start = Math.min(from, to);
    int end = Math.max(from, to);
    int side = boundary >> 1;
    for (int cell = start >> 1; 2L * cell < end; cell++) {
      boolean above = cells.contains(cell, side - 1);
      boolean below = cells.contains(cell, side);
      if (above && below) return true;
      // A corner exactly at an endpoint is a touch, not a crossing.
      if (2L * cell > start
          && ((above && cells.contains(cell - 1, side))
              || (below && cells.contains(cell - 1, side - 1)))) return true;
    }
    return false;
  }

  private static boolean even(int coordinate) {
    return (coordinate & 1) == 0;
  }
}
