package com.github.sbadolankaur.rpg.engine.fall;

import java.util.Objects;
import java.util.UUID;

/**
 * A fall as a record with its own id (RS-ENV-036). Every step on a final fall changes nothing, so a
 * retry, a replay or a double click cannot hurt the creature twice.
 *
 * @param distanceFeet the rounded distance of the whole fall
 * @param remainingFeet the feet still to descend
 * @param overrideDice the DM's number of dice (0 is none), or null
 */
public record Fall(
    UUID id,
    UUID creature,
    int distanceFeet,
    int remainingFeet,
    FallState state,
    String cause,
    Integer overrideDice) {
  public Fall {
    Objects.requireNonNull(id);
    Objects.requireNonNull(creature);
    Objects.requireNonNull(state);
    if (distanceFeet < 0 || remainingFeet < 0 || remainingFeet > distanceFeet) {
      throw new IllegalArgumentException("Invalid fall distance");
    }
  }

  /** A fall that has begun and has not descended yet. */
  public static Fall pending(
      UUID id, UUID creature, int distanceFeet, String cause, Integer overrideDice) {
    return new Fall(
        id, creature, distanceFeet, distanceFeet, FallState.PENDING, cause, overrideDice);
  }

  /**
   * The fall descends the setting's feet as soon as it begins (RS-ENV-041). A fall no longer than
   * that lands at once, and a setting of 0 makes every fall instant.
   */
  public Fall begin(int descentPerRound) {
    if (state != FallState.PENDING) return this;
    return descend(descentPerRound);
  }

  /** The end of one of the creature's own turns while it is still falling. */
  public Fall endOfTurn(int descentPerRound) {
    if (state != FallState.DESCENDING) return this;
    return descend(descentPerRound);
  }

  private Fall descend(int descentPerRound) {
    if (descentPerRound < 0) throw new IllegalArgumentException("A descent cannot be negative");
    if (descentPerRound == 0 || remainingFeet <= descentPerRound) {
      return with(0, FallState.LANDED);
    }
    return with(remainingFeet - descentPerRound, FallState.DESCENDING);
  }

  /** The DM cancels the fall, for example when the creature catches a ledge. */
  public Fall cancel() {
    return state.isFinal() ? this : with(remainingFeet, FallState.CANCELLED);
  }

  /** The DM overrides the number of dice, including none (RS-ENV-038). */
  public Fall overridden(Integer dice) {
    if (state.isFinal()) return this;
    return new Fall(id, creature, distanceFeet, remainingFeet, state, cause, dice);
  }

  /** Whether the creature takes the landing now: the fall has landed and not been cancelled. */
  public boolean landed() {
    return state == FallState.LANDED;
  }

  /** The landing of this fall under the rules of RS-ENV-039. */
  public FallRules.Landing landing(boolean noFallDamageEffect, boolean immune) {
    return FallRules.landing(distanceFeet, overrideDice, noFallDamageEffect, immune);
  }

  private Fall with(int remaining, FallState next) {
    return new Fall(id, creature, distanceFeet, remaining, next, cause, overrideDice);
  }
}
