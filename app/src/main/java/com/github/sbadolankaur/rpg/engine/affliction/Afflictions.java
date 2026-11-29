package com.github.sbadolankaur.rpg.engine.affliction;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The lifecycle of afflictions (RS-MAD-001 to 003, 007, 010, 011). Every function is pure and
 * idempotent by instance id and state, so a replay or a retry ends nothing twice.
 */
public final class Afflictions {
  public static final long SECONDS_PER_MINUTE = 60;
  public static final long SECONDS_PER_HOUR = 3600;

  private Afflictions() {}

  /** The result of a clock advance: the new list, and the instances that ended in this step. */
  public record Expiry(List<Affliction> afflictions, List<Affliction> ended) {}

  /**
   * The duration rolled when an instance starts (RS-MAD-003): short-term madness lasts 1d10
   * minutes, long-term madness 1d10 times 10 hours. Indefinite madness, diseases and poisons have
   * none, and the DM can enter a duration instead.
   *
   * @param d10 the recorded roll of the dice engine, 1 to 10
   */
  public static Long rolledDuration(Affliction.Kind kind, int d10) {
    if (d10 < 1 || d10 > 10) throw new IllegalArgumentException("A d10 shows 1 to 10");
    return switch (kind) {
      case MADNESS_SHORT -> d10 * SECONDS_PER_MINUTE;
      case MADNESS_LONG -> d10 * 10 * SECONDS_PER_HOUR;
      case MADNESS_INDEFINITE, DISEASE, POISON -> null;
    };
  }

  /**
   * An instance starts. The end time is stored on the clock as an absolute second, or left empty.
   *
   * @param durationSeconds the rolled or entered duration, or null for none
   */
  public static Affliction start(
      UUID id,
      UUID creature,
      Affliction.Kind kind,
      UUID source,
      String definitionKey,
      long now,
      Long durationSeconds) {
    if (durationSeconds != null && durationSeconds < 0) {
      throw new IllegalArgumentException("A duration is not negative");
    }
    Long endsAt = durationSeconds == null ? null : Math.addExact(now, durationSeconds);
    return new Affliction(
        id(id),
        kind,
        Affliction.State.ACTIVE,
        endsAt,
        null,
        null,
        creature,
        source,
        definitionKey,
        now,
        0,
        null);
  }

  /**
   * Every live instance whose end time is not after the new time ends with the reason EXPIRED. The
   * end time recorded is the instance's own, and not the time of the advance (RS-MAD-007). A
   * suppressed instance keeps counting and can expire while suppressed.
   */
  public static Expiry expire(List<Affliction> afflictions, long now) {
    var all = new ArrayList<Affliction>();
    var ended = new ArrayList<Affliction>();
    for (var affliction : afflictions) {
      if (affliction.live() && affliction.endsAt() != null && affliction.endsAt() <= now) {
        var done = affliction.ended(affliction.endsAt(), Affliction.EXPIRED);
        all.add(done);
        ended.add(done);
      } else {
        all.add(affliction);
      }
    }
    return new Expiry(List.copyOf(all), List.copyOf(ended));
  }

  /** Calm emotions: an active instance stops having effects while its timer keeps running. */
  public static Affliction suppress(Affliction affliction, long now) {
    var expired = expire(List.of(affliction), now).afflictions().getFirst();
    return expired.suppressed();
  }

  /**
   * The suppression ends. The instance is active again with the time that is left. If it ran out
   * during the suppression it ended as EXPIRED at its own end time and never resumed (RS-ENV-R30).
   */
  public static Affliction resume(Affliction affliction, long now) {
    var expired = expire(List.of(affliction), now).afflictions().getFirst();
    return expired.resumed();
  }

  /** The DM ends any instance at any time (RS-MAD-011). */
  public static Affliction endByDm(Affliction affliction, long now) {
    return affliction.ended(now, Affliction.DM_ENDED);
  }

  /** A cure effect of a spell: it ends the live instances of the kinds it names (RS-MAD-010). */
  public static List<Affliction> cure(
      List<Affliction> afflictions, Set<Affliction.Kind> kinds, long now) {
    var result = new ArrayList<Affliction>();
    for (var affliction : afflictions) {
      boolean hit = affliction.live() && kinds.contains(affliction.kind());
      result.add(hit ? affliction.ended(now, Affliction.CURED) : affliction);
    }
    return List.copyOf(result);
  }

  /** A suppression effect of a spell: it suppresses the active instances of the kinds it names. */
  public static List<Affliction> suppress(
      List<Affliction> afflictions, Set<Affliction.Kind> kinds, long now) {
    var result = new ArrayList<Affliction>();
    for (var affliction : afflictions) {
      result.add(kinds.contains(affliction.kind()) ? suppress(affliction, now) : affliction);
    }
    return List.copyOf(result);
  }

  /**
   * Remove curse and dispel evil can work depending on the source, so the engine does not decide.
   * It lists the live instances of the kinds for the DM to confirm, and changes nothing
   * (RS-MAD-010).
   */
  public static List<Affliction> offeredForCure(
      List<Affliction> afflictions, Set<Affliction.Kind> kinds) {
    var offered = new ArrayList<Affliction>();
    for (var affliction : afflictions) {
      if (affliction.live() && kinds.contains(affliction.kind())) offered.add(affliction);
    }
    return List.copyOf(offered);
  }

  private static UUID id(UUID id) {
    if (id == null) throw new IllegalArgumentException("The application supplies the id");
    return id;
  }
}
