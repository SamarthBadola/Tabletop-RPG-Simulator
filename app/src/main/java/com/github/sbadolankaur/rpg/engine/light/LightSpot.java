package com.github.sbadolankaur.rpg.engine.light;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;

public record LightSpot(LightResult override, boolean magicalDarkness, Cell cell) {
  public static final LightSpot PLAIN = new LightSpot(null, false);

  public LightSpot(LightResult override, boolean magicalDarkness) {
    this(override, magicalDarkness, null);
  }
}
