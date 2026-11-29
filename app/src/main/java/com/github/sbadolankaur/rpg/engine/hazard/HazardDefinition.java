package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.List;

/**
 * A hazard as the engine sees it (RS-ENV-044).
 *
 * @param requiresDmConfirmation a trigger that needs a fact the engine does not have (RS-ENV-056)
 * @param detection the check and DC to notice the hazard, or null when it cannot be searched for
 * @param disabling the check and DC to make it safe, or null when no check can do so
 */
public record HazardDefinition(
    String key,
    TriggerKind trigger,
    boolean hidden,
    boolean resets,
    boolean requiresDmConfirmation,
    List<HazardEffect> effects,
    HazardCheck detection,
    HazardCheck disabling) {
  /** A hazard with no detection or disabling check. */
  public HazardDefinition(
      String key,
      TriggerKind trigger,
      boolean hidden,
      boolean resets,
      boolean requiresDmConfirmation,
      List<HazardEffect> effects) {
    this(key, trigger, hidden, resets, requiresDmConfirmation, effects, null, null);
  }

  public HazardDefinition {
    if (key == null || key.isBlank()) throw new IllegalArgumentException("A hazard needs a key");
    if (trigger == null) throw new IllegalArgumentException("A hazard needs a trigger");
    if (effects == null || effects.isEmpty()) {
      throw new IllegalArgumentException("A hazard needs effects");
    }
    effects = List.copyOf(effects);
  }
}
