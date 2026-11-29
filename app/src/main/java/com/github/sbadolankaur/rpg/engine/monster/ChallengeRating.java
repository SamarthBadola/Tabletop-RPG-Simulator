package com.github.sbadolankaur.rpg.engine.monster;

import java.util.List;
import java.util.Map;

/** The challenge rating tables of Ruleset Specification 12.3 (RS-MON-005, RS-MON-044). */
public final class ChallengeRating {
  private static final Map<String, Integer> FRACTIONS = Map.of("1/8", 25, "1/4", 50, "1/2", 100);
  private static final int[] XP = {
    0, 200, 450, 700, 1100, 1800, 2300, 2900, 3900, 5000, 5900, 7200, 8400, 10000, 11500, 13000,
    15000, 18000, 20000, 22000, 25000, 33000, 41000, 50000, 62000, 75000, 90000, 105000, 120000,
    135000, 155000
  };
  public static final List<String> RATINGS =
      java.util.stream.Stream.concat(
              java.util.stream.Stream.of("0", "1/8", "1/4", "1/2"),
              java.util.stream.IntStream.rangeClosed(1, 30).mapToObj(Integer::toString))
          .toList();

  private ChallengeRating() {}

  /** Accepts the printed forms: a whole number, or one of the fractions 1/8, 1/4 and 1/2. */
  public static String normalize(Object rating) {
    String text = rating instanceof Number number ? Long.toString(number.longValue()) : "" + rating;
    if (!RATINGS.contains(text)) throw new IllegalArgumentException("Unknown challenge rating");
    return text;
  }

  public static int xp(Object rating) {
    String text = normalize(rating);
    return FRACTIONS.containsKey(text) ? FRACTIONS.get(text) : XP[Integer.parseInt(text)];
  }

  /** A challenge rating 0 monster is worth 0 XP, or 10 XP if it can deal damage. */
  public static boolean xpMatches(Object rating, long xp) {
    return xp == xp(rating) || "0".equals(normalize(rating)) && xp == 10;
  }

  public static int proficiencyBonus(Object rating) {
    String text = normalize(rating);
    return FRACTIONS.containsKey(text) ? 2 : Math.max(2, 1 + (Integer.parseInt(text) + 3) / 4);
  }
}
