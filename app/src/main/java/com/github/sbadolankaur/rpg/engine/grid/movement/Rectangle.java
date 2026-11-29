package com.github.sbadolankaur.rpg.engine.grid.movement;

/** A rectangle of squares, with the top-left square and the size. */
public record Rectangle(int x, int y, int width, int height) {
  public Rectangle {
    if (width < 1 || height < 1) throw new IllegalArgumentException("An empty rectangle");
  }

  /** Whether the footprint of the given size at the anchor lies inside the rectangle. */
  boolean holds(int anchorX, int anchorY, int side) {
    return anchorX >= x
        && anchorY >= y
        && anchorX + side <= x + width
        && anchorY + side <= y + height;
  }
}
