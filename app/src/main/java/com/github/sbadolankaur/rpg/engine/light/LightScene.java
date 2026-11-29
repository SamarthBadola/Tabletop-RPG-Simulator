package com.github.sbadolankaur.rpg.engine.light;

/**
 * The light of a scene in version 1: one ambient level, a sunlight flag the DM sets, and the light
 * version that goes up whenever something that lights the scene changes (RS-ENV-006, RS-ENV-008).
 */
public record LightScene(LightLevel ambient, boolean sunlit, long lightVersion) {
  public LightScene {
    if (ambient == null) throw new IllegalArgumentException("An ambient level is required");
    if (lightVersion < 0) throw new IllegalArgumentException("The light version is not negative");
    if (sunlit && ambient == LightLevel.DARKNESS) {
      throw new IllegalArgumentException("A dark scene cannot be sunlit");
    }
  }

  /** The same scene after a change to its light. */
  public LightScene bumped() {
    return new LightScene(ambient, sunlit, Math.addExact(lightVersion, 1));
  }

  public LightResult ambientLight() {
    return new LightResult(ambient, sunlit);
  }
}
