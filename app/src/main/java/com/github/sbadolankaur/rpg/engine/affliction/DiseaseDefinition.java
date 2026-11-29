package com.github.sbadolankaur.rpg.engine.affliction;

/**
 * A disease as the engine sees it (RS-MAD-012). Its numbers are data. A disease shows symptoms
 * after a time on the clock. A saving throw is offered at the end of each long rest, or when the DM
 * asks. Failed saves add to the progress, and after enough of them the disease starts another
 * affliction, as cackle fever starts indefinite madness.
 *
 * @param incubationSeconds the time before symptoms, on the game clock
 * @param failuresForResult the failed saves after which the result starts, or 0 for none
 * @param resultKind the kind of the instance the disease starts
 * @param resultKey the definition key of that instance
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
