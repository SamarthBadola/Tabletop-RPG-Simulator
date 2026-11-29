package com.github.sbadolankaur.rpg.engine.spell;

import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.combat.Exhaustion;
import com.github.sbadolankaur.rpg.engine.kernel.HitPointRules;
import java.util.List;

public final class SpellHealth {
  public static final String AIDED = "srd-5.1:aided";
  public static final String HEROISM_TEMP_HP = "srd-5.1:heroism-temp-hp";

  private SpellHealth() {}

  public static int aidBonus(List<ConditionInstance> effects) {
    return effects.stream()
        .filter(effect -> effect.key().equals(AIDED) && effect.spell() != null)
        .mapToInt(effect -> SpellScaling.aidHitPoints(effect.spell().slotLevel()))
        .max()
        .orElse(0);
  }

  /** Each reduction is one effect keyed with its amount; they add up until a long rest. */
  public static final String HP_MAX_REDUCTION = "srd-5.1:hp-max-reduction:";

  public static int reduction(List<ConditionInstance> effects) {
    return effects.stream()
        .filter(effect -> effect.key().startsWith(HP_MAX_REDUCTION))
        .mapToInt(effect -> Integer.parseInt(effect.key().substring(HP_MAX_REDUCTION.length())))
        .sum();
  }

  /** The net change to the maximum from Aid and from hit point maximum reductions. */
  public static int maximumShift(List<ConditionInstance> effects) {
    return aidBonus(effects) - reduction(effects);
  }

  /** A maximum reduced to 0 kills (RS-MON-016). */
  public static boolean reducedToZero(int base, List<ConditionInstance> effects) {
    return base + maximumShift(effects) <= 0;
  }

  public static int maximum(int base, int exhaustion, List<ConditionInstance> effects) {
    int shifted = Math.max(1, Math.addExact(base, maximumShift(effects)));
    return Exhaustion.maximumHp(shifted, exhaustion);
  }

  public static CombatHealth clearTemporary(CombatHealth health) {
    return new CombatHealth(
        health.current(),
        health.maximum(),
        0,
        health.state(),
        health.successes(),
        health.failures());
  }

  public static CombatHealth adjust(CombatHealth previous, int maximum) {
    if (previous.maximum() == maximum) return previous;
    if (previous.state() == CombatHealth.State.DEAD)
      return new CombatHealth(0, maximum, previous.temporary(), previous.state(), 0, 3);
    int hp = HitPointRules.afterMaximumChange(previous.current(), previous.maximum(), maximum);
    if (hp == 0)
      return new CombatHealth(
          0,
          maximum,
          previous.temporary(),
          previous.state(),
          previous.successes(),
          previous.failures());
    return CombatHealth.of(hp, maximum, previous.temporary());
  }
}
