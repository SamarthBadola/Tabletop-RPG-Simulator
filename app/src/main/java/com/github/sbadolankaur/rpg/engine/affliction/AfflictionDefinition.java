package com.github.sbadolankaur.rpg.engine.affliction;

import java.util.List;

/** The effects of a table result or a disease, found by the definition key of an instance. */
public record AfflictionDefinition(String key, List<AfflictionEffect> effects) {
  public AfflictionDefinition {
    if (key == null || key.isBlank())
      throw new IllegalArgumentException("A definition needs a key");
    effects = List.copyOf(effects);
  }
}
