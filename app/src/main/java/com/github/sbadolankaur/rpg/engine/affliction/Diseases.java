package com.github.sbadolankaur.rpg.engine.affliction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Diseases on the affliction record (RS-MAD-012, RS-ENV-053). A disease is one instance for each
 * infected creature. It keeps its progress, is offered its saving throw at the end of a long rest,
 * and can start another instance that records its cause (RS-ENV-R31). A long rest never ends
 * madness.
 */
public final class Diseases {
  private Diseases() {}

  /** The disease after a saving throw, and the instance it started, or null. */
  public record SaveResult(Affliction disease, Affliction started) {}

  /** Whether symptoms show yet. A disease with none is visible to the DM only (RS-MAD-011). */
  public static boolean showingSymptoms(
      Affliction disease, DiseaseDefinition definition, long now) {
    return now >= Math.addExact(disease.startedAt(), definition.incubationSeconds());
  }

  /**
   * The diseases that are offered a saving throw at the end of a long rest: every active disease,
   * in order. Madness and poisons are not offered one, and a long rest does not end them.
   */
  public static List<Affliction> offeredAtLongRest(List<Affliction> afflictions) {
    var offered = new ArrayList<Affliction>();
    for (var affliction : afflictions) {
      if (affliction.kind() == Affliction.Kind.DISEASE
          && affliction.state() == Affliction.State.ACTIVE) {
        offered.add(affliction);
      }
    }
    return List.copyOf(offered);
  }

  /**
   * The result of one saving throw. A failure adds one to the progress. When the progress reaches
   * the failures that the data asks for, the disease starts its result as a new instance of its
   * own, and that instance records the disease as its cause. A success changes nothing: the disease
   * keeps its progress.
   *
   * @param newId the id of the instance that may start, supplied by the application
   * @param resultDuration the rolled or entered duration of that instance, or null for none
   */
  public static SaveResult resolveSave(
      Affliction disease,
      DiseaseDefinition definition,
      boolean success,
      UUID newId,
      long now,
      Long resultDuration) {
    if (disease.state() != Affliction.State.ACTIVE || success) {
      return new SaveResult(disease, null);
    }
    int progress = disease.progress() + 1;
    var next = withProgress(disease, progress);
    if (definition.failuresForResult() == 0 || progress != definition.failuresForResult()) {
      return new SaveResult(next, null);
    }
    var started =
        Afflictions.start(
            newId,
            disease.creature(),
            definition.resultKind(),
            disease.source(),
            definition.resultKey(),
            now,
            resultDuration);
    return new SaveResult(next, withCause(started, disease.id()));
  }

  private static Affliction withProgress(Affliction a, int progress) {
    return new Affliction(
        a.id(),
        a.kind(),
        a.state(),
        a.endsAt(),
        a.endedAt(),
        a.endReason(),
        a.creature(),
        a.source(),
        a.definitionKey(),
        a.startedAt(),
        progress,
        a.causedBy());
  }

  private static Affliction withCause(Affliction a, UUID cause) {
    return new Affliction(
        a.id(),
        a.kind(),
        a.state(),
        a.endsAt(),
        a.endedAt(),
        a.endReason(),
        a.creature(),
        a.source(),
        a.definitionKey(),
        a.startedAt(),
        a.progress(),
        cause);
  }
}
