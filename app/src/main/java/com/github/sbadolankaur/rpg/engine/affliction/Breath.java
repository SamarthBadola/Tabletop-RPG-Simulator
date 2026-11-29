package com.github.sbadolankaur.rpg.engine.affliction;

/**
 * Breath (RS-ENV-045, RS-ENV-046). A creature holds its breath for 1 minute plus its Constitution
 * modifier in minutes, at least 30 seconds. When it runs out of breath, or is choking, it survives
 * a number of rounds equal to its Constitution modifier, at least 1. At the start of its next turn
 * after that it drops to 0 hit points and is dying, with the suffocating marker. The marker blocks
 * healing and stabilizing until the DM says the creature can breathe. Death saving throws are made
 * as usual while it is set.
 *
 * @param heldSince the clock second at which the creature started holding its breath (HOLDING)
 * @param roundsLeft the rounds it can still survive (CHOKING)
 * @param suffocating the marker on the dying state
 */
public record Breath(State state, Long heldSince, Integer roundsLeft, boolean suffocating) {
  public static final long MINIMUM_HOLD_SECONDS = 30;
  public static final long SECONDS_PER_MINUTE = 60;
  public static final Breath NORMAL = new Breath(State.NORMAL, null, null, false);

  public enum State {
    NORMAL,
    HOLDING,
    CHOKING
  }

  /** The result of the start of the creature's turn. */
  public record TurnStep(Breath breath, boolean droppedToZero) {}

  public Breath {
    if (state == null) throw new IllegalArgumentException("A breath needs a state");
    if ((state == State.HOLDING) != (heldSince != null)) {
      throw new IllegalArgumentException("Only HOLDING has a start time");
    }
    if ((state == State.CHOKING) != (roundsLeft != null)) {
      throw new IllegalArgumentException("Only CHOKING has rounds left");
    }
    if (suffocating && state != State.CHOKING) {
      throw new IllegalArgumentException("Only a choking creature suffocates");
    }
    if (roundsLeft != null && roundsLeft < 0) {
      throw new IllegalArgumentException("Rounds are not negative");
    }
  }

  /** Seconds a creature can hold its breath: 1 plus the modifier in minutes, at least 30. */
  public static long holdSeconds(int constitutionModifier) {
    long minutes = 1L + constitutionModifier;
    return Math.max(MINIMUM_HOLD_SECONDS, minutes * SECONDS_PER_MINUTE);
  }

  /** Rounds a choking creature survives: the modifier, at least 1. */
  public static int chokingRounds(int constitutionModifier) {
    return Math.max(1, constitutionModifier);
  }

  /** The creature starts holding its breath, for example when it is pushed into deep water. */
  public Breath startHolding(long now) {
    return state == State.NORMAL ? new Breath(State.HOLDING, now, null, false) : this;
  }

  /** The clock moves HOLDING to CHOKING when the breath runs out. */
  public Breath advanceClock(long now, int constitutionModifier) {
    if (state != State.HOLDING) return this;
    if (now < Math.addExact(heldSince, holdSeconds(constitutionModifier))) return this;
    return choking(constitutionModifier);
  }

  /** The creature is choking at once, such as a strangled creature that held no breath. */
  public Breath startChoking(int constitutionModifier) {
    return state == State.CHOKING ? this : choking(constitutionModifier);
  }

  /**
   * The start of the creature's own turn (E-123). A choking creature with rounds left loses one. At
   * the start of its next turn after that it drops to 0 hit points and is dying, and the
   * suffocating marker is set. The caller applies the drop.
   */
  public TurnStep startOfTurn() {
    if (state != State.CHOKING || suffocating) return new TurnStep(this, false);
    if (roundsLeft > 0) {
      return new TurnStep(new Breath(State.CHOKING, null, roundsLeft - 1, false), false);
    }
    return new TurnStep(new Breath(State.CHOKING, null, 0, true), true);
  }

  /** The DM marks that the creature can breathe. This clears every state and the marker. */
  public Breath breathes() {
    return NORMAL;
  }

  /** The suffocating marker blocks healing (RS-ENV-046). */
  public boolean canBeHealed() {
    return !suffocating;
  }

  /** The suffocating marker blocks stabilizing (RS-ENV-046). */
  public boolean canBeStabilized() {
    return !suffocating;
  }

  /** Death saving throws are made as usual while the marker is set (RS-ENV-046). */
  public boolean makesDeathSaves() {
    return true;
  }

  private static Breath choking(int constitutionModifier) {
    return new Breath(State.CHOKING, null, chokingRounds(constitutionModifier), false);
  }
}
