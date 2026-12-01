package com.github.sbadolankaur.rpg.engine.light;

import java.util.Collection;

/**
 * The light at one place: its level and whether it is sunlight (RS-ENV-007). Light is derived and
 * never stored on a creature (RS-ENV-008).
 */
public record LightResult(LightLevel level, boolean sunlit) {
  public LightResult {
    if (level == null) throw new IllegalArgumentException("A light level is required");
    if (sunlit && level == LightLevel.DARKNESS) {
      throw new IllegalArgumentException("Darkness cannot be sunlight");
    }
  }

  public static final LightResult DARK = new LightResult(LightLevel.DARKNESS, false);

  /**
   * The best level of several inputs that reach the same place (RS-ENV-005). The result is sunlight
   * when an input at the winning level is sunlight, so a torch in a dark room is not sunlight and
   * the same room in daylight stays bright sunlight.
   */
  public static LightResult bestOf(Collection<LightResult> inputs) {
    if (inputs.isEmpty()) return DARK;
    var best = LightLevel.DARKNESS;
    for (var input : inputs) best = best.best(input.level());
    boolean sunlit = false;
    for (var input : inputs) sunlit |= input.level() == best && input.sunlit();
    return new LightResult(best, sunlit);
  }
}
