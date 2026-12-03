package com.github.sbadolankaur.rpg.engine.light;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;

/** The location and DM override for a lighting query. Unmapped queries have no cell. */
public record LightSpot(LightResult override, boolean magicalDarkness, Cell cell) {
  public static final LightSpot PLAIN = new LightSpot(null, false);

  public LightSpot(LightResult override, boolean magicalDarkness) {
    this(override, magicalDarkness, null);
  }
}
