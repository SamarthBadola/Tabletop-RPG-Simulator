package com.github.sbadolankaur.rpg.engine.affliction;

import java.util.UUID;

/**
 * A tracked affliction on one creature (RS-MAD-001). The times are seconds on the game clock.
 * {@code endsAt} is empty for indefinite madness and for diseases. A suppressed instance keeps
 * counting, so {@code endsAt} never moves (RS-MAD-010).
 *
 * @param endReason EXPIRED, CURED, DAMAGED or DM_ENDED once the instance has ended
 * @param definitionKey the table result or disease that names its effects, or null
 * @param progress the counter of a disease (RS-MAD-012)
 * @param causedBy the instance that started this one, or null
 */
public record Affliction(
    UUID id,
    Kind kind,
    State state,
    Long endsAt,
    Long endedAt,
    String endReason,
    UUID creature,
    UUID source,
    String definitionKey,
    long startedAt,
    int progress,
    UUID causedBy,
    Details details,
    Timing timing) {
  public static final String EXPIRED = "EXPIRED";
  public static final String CURED = "CURED";
  public static final String DAMAGED = "DAMAGED";
  public static final String DM_ENDED = "DM_ENDED";

  public enum Kind {
    MADNESS_SHORT,
    MADNESS_LONG,
    MADNESS_INDEFINITE,
    DISEASE,
    POISON
  }

  public enum State {
    ACTIVE,
    SUPPRESSED,
    ENDED
  }

  /** An affliction with only the fields the Paladin's Lay on Hands needs. */
  public Affliction(UUID id, Kind kind, State state, Long endsAt, Long endedAt, String endReason) {
    this(id, kind, state, endsAt, endedAt, endReason, null, null, null, 0L, 0, null);
  }

  public Affliction(
      UUID id,
      Kind kind,
      State state,
      Long endsAt,
      Long endedAt,
      String endReason,
      UUID creature,
      UUID source,
      String definitionKey,
      long startedAt,
      int progress,
      UUID causedBy) {
    this(
        id,
        kind,
        state,
        endsAt,
        endedAt,
        endReason,
        creature,
        source,
        definitionKey,
        startedAt,
        progress,
        causedBy,
        Details.EMPTY,
        Timing.IMMEDIATE);
  }

  public record Timing(
      Long activationAt,
      boolean applied,
      Integer currentDc,
      Long suppressedUntil,
      Long nextRepeatAt) {
    public Timing(Long activationAt, boolean applied, Integer currentDc) {
      this(activationAt, applied, currentDc, null, null);
    }

    static final Timing IMMEDIATE = new Timing(null, true, null);

    public Timing {
      if (activationAt != null && activationAt < 0
          || !applied && activationAt == null
          || currentDc != null && currentDc < 0)
        throw new IllegalArgumentException("Invalid affliction timing");
    }

    public boolean due(long seconds) {
      return !applied && activationAt <= seconds;
    }

    public Timing activated() {
      return new Timing(activationAt, true, currentDc, suppressedUntil, nextRepeatAt);
    }

    public Timing dc(int next) {
      return new Timing(activationAt, applied, next, suppressedUntil, nextRepeatAt);
    }

    public Timing suppression(Long until) {
      return new Timing(activationAt, applied, currentDc, until, nextRepeatAt);
    }

    public Timing repeatAt(Long deadline) {
      return new Timing(activationAt, applied, currentDc, suppressedUntil, deadline);
    }
  }

  public record Details(
      Integer conditionRoll, String chosenCondition, boolean toggleOn, String note) {
    static final Details EMPTY = new Details(null, null, false, null);

    public Details {
      if ((conditionRoll == null) != (chosenCondition == null)
          || conditionRoll != null && (conditionRoll < 1 || conditionRoll > 100))
        throw new IllegalArgumentException("A chosen condition needs a d100 result");
    }
  }

  public Affliction {
    if (details == null) details = Details.EMPTY;
    if (timing == null) timing = Timing.IMMEDIATE;
    if (id == null || kind == null || state == null) {
      throw new IllegalArgumentException("An affliction needs an id, a kind and a state");
    }
    if (startedAt < 0 || progress < 0) {
      throw new IllegalArgumentException("A time and a progress are not negative");
    }
  }

  public Long nextDeadline() {
    return switch (state) {
      case ENDED -> null;
      case SUPPRESSED -> timing.suppressedUntil();
      case ACTIVE -> timing.applied() ? timing.nextRepeatAt() : timing.activationAt();
    };
  }

  public boolean canLayOnHandsCure(long now) {
    return state == State.ACTIVE
        && (endsAt == null || now < endsAt)
        && (kind == Kind.DISEASE || kind == Kind.POISON);
  }

  public Affliction cure(long now) {
    return ended(now, CURED);
  }

  /** Whether the instance still counts: ACTIVE or SUPPRESSED. */
  public boolean live() {
    return state != State.ENDED;
  }

  /** The instance ended at the given time for the given reason. Ending twice does nothing. */
  public Affliction ended(long at, String reason) {
    if (state == State.ENDED) return this;
    return with(State.ENDED, at, reason);
  }

  public Affliction suppressed() {
    return state == State.ACTIVE ? with(State.SUPPRESSED, endedAt, endReason) : this;
  }

  public Affliction resumed() {
    return state == State.SUPPRESSED ? with(State.ACTIVE, endedAt, endReason) : this;
  }

  /** Seconds left for the player's sheet, or null when there is no end time. */
  public Long timeLeft(long now) {
    return endsAt == null ? null : Math.max(0L, endsAt - now);
  }

  public Affliction withDetails(Details next) {
    return new Affliction(
        id,
        kind,
        state,
        endsAt,
        endedAt,
        endReason,
        creature,
        source,
        definitionKey,
        startedAt,
        progress,
        causedBy,
        next,
        timing);
  }

  public Affliction toggle(boolean on) {
    return withDetails(
        new Details(details.conditionRoll(), details.chosenCondition(), on, details.note()));
  }

  public Affliction advance(Timing next, int nextProgress, Long deadline) {
    return new Affliction(
        id,
        kind,
        state,
        deadline,
        endedAt,
        endReason,
        creature,
        source,
        definitionKey,
        startedAt,
        nextProgress,
        causedBy,
        details,
        next);
  }

  public Affliction causedBy(UUID cause) {
    return new Affliction(
        id,
        kind,
        state,
        endsAt,
        endedAt,
        endReason,
        creature,
        source,
        definitionKey,
        startedAt,
        progress,
        cause,
        details,
        timing);
  }

  private Affliction with(State next, Long end, String reason) {
    return new Affliction(
        id,
        kind,
        next,
        endsAt,
        end,
        reason,
        creature,
        source,
        definitionKey,
        startedAt,
        progress,
        causedBy,
        details,
        timing);
  }
}
