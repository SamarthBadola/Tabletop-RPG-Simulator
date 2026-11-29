package com.github.sbadolankaur.rpg.engine.light;

/**
 * What is known about one place for light in version 1. {@code override} is the DM's lightOverride
 * of a creature (null when there is none). {@code magicalDarkness} is the MAGICAL_DARKNESS zone
 * flag (RS-ENV-004). Version 1.5 replaces this by a cell of the map.
 */
public record LightSpot(LightResult override, boolean magicalDarkness) {
  public static final LightSpot PLAIN = new LightSpot(null, false);
}
