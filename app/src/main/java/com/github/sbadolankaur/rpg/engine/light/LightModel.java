package com.github.sbadolankaur.rpg.engine.light;

/** The port that answers the light at a place (E-134). No rule reads light any other way. */
public interface LightModel {
  LightResult lightAt(LightScene scene, LightSpot spot);
}
