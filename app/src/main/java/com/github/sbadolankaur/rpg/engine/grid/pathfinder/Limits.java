package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import java.util.function.LongSupplier;

/**
 * The safety limits of a search (spec 7). The clock is injected so that the engine never reads the
 * time itself and a test can make the deadline pass.
 *
 * @param expansionCap the most expansions allowed, 100,000 in the contract
 * @param deadlineNanos the time allowed, 200 ms in the contract
 * @param nanoClock a monotonic clock in nanoseconds
 */
public record Limits(int expansionCap, long deadlineNanos, LongSupplier nanoClock) {
  public static final int EXPANSION_CAP = 100_000;
  public static final long DEADLINE_NANOS = 200_000_000L;

  /** How often the clock is read. */
  static final int CLOCK_INTERVAL = 1_024;

  /** The limits of the contract. */
  public static Limits standard(LongSupplier nanoClock) {
    return new Limits(EXPANSION_CAP, DEADLINE_NANOS, nanoClock);
  }
}
