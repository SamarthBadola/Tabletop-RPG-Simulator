package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.List;

/**
 * A hazard as the engine sees it (RS-ENV-044). Detection and disabling are added with the checks.
 *
 * @param requiresDmConfirmation a trigger that needs a fact the engine does not have (RS-ENV-056)
 */
public record HazardDefinition(
    String key,
    TriggerKind trigger,
    boolean hidden,
    boolean resets,
    boolean requiresDmConfirmation,
    List<HazardEffect> effects) {
  public HazardDefinition {
    if (key == null || key.isBlank()) throw new IllegalArgumentException("A hazard needs a key");
    if (trigger == null) throw new IllegalArgumentException("A hazard needs a trigger");
    if (effects == null || effects.isEmpty()) {
      throw new IllegalArgumentException("A hazard needs effects");
    }
    effects = List.copyOf(effects);
  }
}
