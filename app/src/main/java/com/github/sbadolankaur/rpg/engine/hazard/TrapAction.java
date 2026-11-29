package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.List;

/**
 * One turn of a complex trap, from its data: its effects, and whether it is the last one (such as
 * the rolling sphere stopping at the end of its path).
 */
public record TrapAction(String name, List<HazardEffect> effects, boolean last) {
  public TrapAction {
    if (name == null || name.isBlank())
      throw new IllegalArgumentException("An action needs a name");
    effects = List.copyOf(effects);
  }
}
