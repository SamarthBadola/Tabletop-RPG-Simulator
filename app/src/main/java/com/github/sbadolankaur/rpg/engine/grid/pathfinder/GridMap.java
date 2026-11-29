package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.List;

/**
 * The cost map the search reads (spec 3). A digit 0 is blocked and 1 to 9 is the multiplier for
 * entering the cell. A noStop cell can be passed through but not ended on.
 */
public final class GridMap {
  public static final int MAX_SIDE = 200;
  public static final int MAX_NO_STOP = 10_000;

  private final int width;
  private final int height;
  private final int[] multiplier;
  private final boolean[] noStop;

  private GridMap(int width, int height, int[] multiplier, boolean[] noStop) {
    this.width = width;
    this.height = height;
    this.multiplier = multiplier;
    this.noStop = noStop;
  }

  /** Builds and checks a map from the rows of digits and the noStop cells. */
  public static GridMap of(int width, int height, List<String> rows, List<Cell> noStopCells) {
    if (width < 1 || width > MAX_SIDE) throw new InvalidRequestException("/width", "width");
    if (height < 1 || height > MAX_SIDE) throw new InvalidRequestException("/height", "height");
    if (rows.size() != height) throw new InvalidRequestException("/cells", "row count");
    var multiplier = new int[width * height];
    for (int y = 0; y < height; y++) {
      var row = rows.get(y);
      if (row.length() != width) throw new InvalidRequestException("/cells/" + y, "row length");
      for (int x = 0; x < width; x++) {
        char digit = row.charAt(x);
        if (digit < '0' || digit > '9') throw new InvalidRequestException("/cells/" + y, "digit");
        multiplier[y * width + x] = digit - '0';
      }
    }
    if (noStopCells.size() > MAX_NO_STOP) throw new InvalidRequestException("/noStop", "too many");
    var noStop = new boolean[width * height];
    for (int i = 0; i < noStopCells.size(); i++) {
      var cell = noStopCells.get(i);
      if (cell.x() < 0 || cell.x() >= width || cell.y() < 0 || cell.y() >= height) {
        throw new InvalidRequestException("/noStop/" + i, "outside the grid");
      }
      if (multiplier[cell.y() * width + cell.x()] == 0) {
        throw new InvalidRequestException("/noStop/" + i, "a blocked cell");
      }
      noStop[cell.y() * width + cell.x()] = true;
    }
    return new GridMap(width, height, multiplier, noStop);
  }

  public int width() {
    return width;
  }

  public int height() {
    return height;
  }

  public boolean inside(int x, int y) {
    return x >= 0 && x < width && y >= 0 && y < height;
  }

  public int multiplier(int x, int y) {
    return multiplier[y * width + x];
  }

  public boolean blocked(int x, int y) {
    return multiplier[y * width + x] == 0;
  }

  public boolean noStop(int x, int y) {
    return noStop[y * width + x];
  }
}
