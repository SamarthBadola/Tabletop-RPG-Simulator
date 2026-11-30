package com.github.sbadolankaur.rpg.engine.monster;

import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.dice.RandomSource;
import com.github.sbadolankaur.rpg.engine.dice.RollResult;

/** Starting hit points are resolved once per monster instance (RS-MON-012). */
public final class MonsterSpawner {
  private MonsterSpawner() {}

  public enum HitPointMethod {
    AVERAGE,
    ROLLED
  }

  public record HitPoints(int maximum, RollResult roll) {}

  public static HitPoints hitPoints(
      int average, String dice, HitPointMethod method, RandomSource random) {
    return switch (method) {
      case AVERAGE -> new HitPoints(average, null);
      case ROLLED -> {
        var roll = DiceExpression.parse(dice).roll(random);
        yield new HitPoints(Math.max(1, roll.total()), roll);
      }
    };
  }
}
