package com.github.sbadolankaur.rpg.engine.monster;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.monster.ZeroHitPointHook.Damage;
import com.github.sbadolankaur.rpg.engine.monster.ZeroHitPointHook.DelayDeath;
import com.github.sbadolankaur.rpg.engine.monster.ZeroHitPointHook.Outcome;
import com.github.sbadolankaur.rpg.engine.monster.ZeroHitPointHook.Save;
import com.github.sbadolankaur.rpg.engine.monster.ZeroHitPointHook.StayUp;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** T-64, T-65 and the pure part of T-66. */
class ZeroHitPointHookTest {
  private static final StayUp UNDEAD_FORTITUDE = new StayUp("con", 5, Set.of("radiant"), true, 1);

  private static Damage slashing(int taken, boolean critical) {
    return new Damage(taken, Set.of("slashing"), critical, false);
  }

  @Test
  void workedExampleG1ZombieSavesAgainstDcFivePlusTheDamageTaken() {
    var asked = new ArrayList<Save>();
    var result =
        ZeroHitPointHook.resolve(
            slashing(7, false),
            List.of(UNDEAD_FORTITUDE),
            save -> {
              asked.add(save);
              return true;
            });
    assertThat(asked).containsExactly(new Save("con", 12));
    assertThat(result.outcome()).isEqualTo(Outcome.STAYS_UP);
    assertThat(result.hitPoints()).isEqualTo(1);
  }

  @Test
  void aFailedSaveLeavesTheZombieDead() {
    var result =
        ZeroHitPointHook.resolve(slashing(7, false), List.of(UNDEAD_FORTITUDE), s -> false);
    assertThat(result.outcome()).isEqualTo(Outcome.DIES);
    assertThat(result.saves()).hasSize(1);
  }

  @Test
  void aCriticalHitAndAnyRadiantDamageInTheInstanceAllowNoSave() {
    var asked = new ArrayList<Save>();
    ZeroHitPointHook.Result critical =
        ZeroHitPointHook.resolve(
            slashing(7, true),
            List.of(UNDEAD_FORTITUDE),
            save -> {
              asked.add(save);
              return true;
            });
    var mixed =
        ZeroHitPointHook.resolve(
            new Damage(10, Set.of("slashing", "radiant"), false, false),
            List.of(UNDEAD_FORTITUDE),
            save -> {
              asked.add(save);
              return true;
            });
    assertThat(asked).isEmpty();
    assertThat(critical.outcome()).isEqualTo(Outcome.DIES);
    assertThat(mixed.outcome()).isEqualTo(Outcome.DIES);
  }

  @Test
  void instantDeathIsCheckedFirstAndNeverReplaced() {
    var result =
        ZeroHitPointHook.resolve(
            new Damage(40, Set.of("slashing"), false, true),
            List.of(UNDEAD_FORTITUDE, new DelayDeath()),
            save -> true);
    assertThat(result.outcome()).isEqualTo(Outcome.DIES);
    assertThat(result.saves()).isEmpty();
  }

  @Test
  void handlersRunInTheFixedOrderAndTheFirstThatStopsTheOutcomeEndsTheChain() {
    var order = new ArrayList<String>();
    var stayed =
        ZeroHitPointHook.resolve(
            slashing(3, false),
            List.of(new DelayDeath(), UNDEAD_FORTITUDE),
            save -> {
              order.add("save");
              return true;
            });
    assertThat(stayed.outcome()).isEqualTo(Outcome.STAYS_UP);
    assertThat(order).containsExactly("save");
    var delayed =
        ZeroHitPointHook.resolve(
            slashing(3, false), List.of(new DelayDeath(), UNDEAD_FORTITUDE), save -> false);
    assertThat(delayed.outcome()).isEqualTo(Outcome.DELAYED);
    assertThat(delayed.saves()).hasSize(1);
  }

  @Test
  void aCreatureWithoutHandlersDies() {
    assertThat(ZeroHitPointHook.resolve(slashing(3, false), List.of(), s -> true).outcome())
        .isEqualTo(Outcome.DIES);
  }

  @Test
  void trollRegenerationFollowsTheSuppressionRules() {
    var troll = new Regeneration(10, Set.of("acid", "fire"));
    assertThat(troll.suppressedBy("fire", 5)).isTrue();
    assertThat(troll.suppressedBy("fire", 0)).isFalse();
    assertThat(troll.suppressedBy("slashing", 9)).isFalse();
    assertThat(Regeneration.atStartOfTurn(true, false)).isEqualTo(Regeneration.Turn.REGAINS);
    assertThat(Regeneration.atStartOfTurn(true, true)).isEqualTo(Regeneration.Turn.DIES);
    assertThat(Regeneration.atStartOfTurn(false, true)).isEqualTo(Regeneration.Turn.SUPPRESSED);
  }
}
