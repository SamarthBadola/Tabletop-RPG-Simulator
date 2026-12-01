package com.github.sbadolankaur.rpg.engine.kernel;

import java.util.Map;
import java.util.function.ToLongFunction;

/** An authored delay whose result is stored as an absolute game-clock second. */
public record Delay(Kind kind, String dice, Unit unit) {
  public enum Kind {
    AFTER,
    NEXT_MIDNIGHT
  }

  public enum Unit {
    MINUTES(60),
    HOURS(3_600),
    DAYS(GameClock.SECONDS_PER_DAY);
    private final long seconds;

    Unit(long seconds) {
      this.seconds = seconds;
    }
  }

  public static Delay from(Map<?, ?> fields) {
    return switch (String.valueOf(fields.get("kind"))) {
      case "after" ->
          new Delay(
              Kind.AFTER,
              (String) fields.get("dice"),
              Unit.valueOf(String.valueOf(fields.get("unit")).toUpperCase(java.util.Locale.ROOT)));
      case "next_midnight" -> new Delay(Kind.NEXT_MIDNIGHT, null, null);
      default -> throw new IllegalArgumentException("Unknown delay kind");
    };
  }

  public long endAt(long now, int startTimeOfDay, ToLongFunction<String> roll) {
    if (kind == Kind.NEXT_MIDNIGHT) {
      long remaining = GameClock.SECONDS_PER_DAY - GameClock.timeOfDay(now, startTimeOfDay);
      return Math.addExact(now, remaining);
    }
    long units = roll.applyAsLong(dice);
    if (units < 1) throw new IllegalArgumentException("A delay must be positive");
    return Math.addExact(now, Math.multiplyExact(units, unit.seconds));
  }
}
