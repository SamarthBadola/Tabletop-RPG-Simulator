package com.github.sbadolankaur.rpg.engine.affliction;

/**
 * A disease as the engine sees it (RS-MAD-012); its numbers are data. Symptoms show after a time on
 * the clock. A save is offered at the end of each long rest, or when the DM asks. Failed saves add
 * progress, and enough of them start another affliction, as cackle fever starts indefinite
 * madness. @param incubationSeconds time before symptoms, in game seconds @param failuresForResult
 * failed saves before the result starts, or 0 for none @param resultKind the kind of the instance
 * it starts @param resultKey that instance's definition key
 */
public record DiseaseDefinition(
    String key,
    long incubationSeconds,
    String saveAbility,
    int dc,
    int failuresForResult,
    Affliction.Kind resultKind,
    String resultKey) {
  public DiseaseDefinition {
    if (key == null || key.isBlank()) throw new IllegalArgumentException("A disease needs a key");
    if (saveAbility == null) throw new IllegalArgumentException("A disease needs a saving throw");
    if (dc < 1 || dc > 40) throw new IllegalArgumentException("A DC is from 1 to 40");
    if (incubationSeconds < 0 || failuresForResult < 0) {
      throw new IllegalArgumentException("A time and a count are not negative");
    }
    if (failuresForResult > 0 && (resultKind == null || resultKey == null)) {
      throw new IllegalArgumentException("A result needs a kind and a key");
    }
  }
}
