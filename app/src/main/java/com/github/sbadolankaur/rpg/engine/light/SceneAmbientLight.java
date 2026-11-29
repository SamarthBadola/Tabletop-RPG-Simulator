package com.github.sbadolankaur.rpg.engine.light;

import java.util.List;

/**
 * The version 1 light model: the scene's ambient light and the DM's override per creature
 * (RS-ENV-006). Emitters and zones other than magical darkness arrive with the map.
 */
public final class SceneAmbientLight implements LightModel {
  @Override
  public LightResult lightAt(LightScene scene, LightSpot spot) {
    if (spot.override() != null) return spot.override();
    var best = LightResult.bestOf(List.of(scene.ambientLight()));
    if (spot.magicalDarkness()) return LightResult.DARK;
    return best;
  }
}
