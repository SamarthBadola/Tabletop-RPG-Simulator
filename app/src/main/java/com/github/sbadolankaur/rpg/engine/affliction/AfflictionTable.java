package com.github.sbadolankaur.rpg.engine.affliction;

import java.util.ArrayList;
import java.util.List;

/**
 * A table of afflictions picked by one roll, such as the three madness tables on a d100
 * (RS-MAD-002, RS-MAD-004 to 006). The rows cover every face of the die once. The roll comes from
 * the dice engine and is recorded, so it replays unchanged. The DM can pick a row instead.
 */
public record AfflictionTable(int faces, List<Row> rows) {
  /** The faces from {@code from} to {@code to}, both included, give this affliction. */
  public record Row(int from, int to, String affliction) {
    public Row {
      if (from < 1 || to < from) throw new IllegalArgumentException("A row needs a range");
      if (affliction == null || affliction.isBlank()) {
        throw new IllegalArgumentException("A row needs an affliction");
      }
    }
  }

  public AfflictionTable {
    if (faces < 2) throw new IllegalArgumentException("A die has at least two faces");
    rows = List.copyOf(rows);
    int next = 1;
    for (var row : rows) {
      if (row.from() != next) {
        throw new IllegalArgumentException("The rows must cover every face once, in order");
      }
      next = row.to() + 1;
    }
    if (next != faces + 1) {
      throw new IllegalArgumentException("The rows must cover every face once, in order");
    }
  }

  /** The affliction of a recorded roll. */
  public String pick(int roll) {
    if (roll < 1 || roll > faces) throw new IllegalArgumentException("The roll is not on the die");
    for (var row : rows) {
      if (roll <= row.to()) return row.affliction();
    }
    throw new IllegalStateException("Unreachable: the rows cover the die");
  }

  /** The rows by index, for the DM who picks one (RS-MAD-002). */
  public String row(int index) {
    if (index < 0 || index >= rows.size()) {
      throw new IllegalArgumentException("There is no such row");
    }
    return rows.get(index).affliction();
  }

  /** The faces of one row, for showing the table. */
  public List<Integer> facesOf(int index) {
    var row = rows.get(index);
    var faces = new ArrayList<Integer>();
    for (int face = row.from(); face <= row.to(); face++) faces.add(face);
    return List.copyOf(faces);
  }
}
