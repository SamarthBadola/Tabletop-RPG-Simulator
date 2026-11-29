package com.github.sbadolankaur.rpg.engine.hazard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-92, the poison part: a delivery, a save, a timer on the clock and its own source tag. */
class PoisonsTest {
  private static final UUID ANNA = new UUID(0, 1);
  private static final UUID FIRST = new UUID(0, 21);
  private static final UUID SECOND = new UUID(0, 22);
  private static final String POISONED = "srd-5.1:poisoned";

  private static final class Scripted implements PoisonRolls {
    final List<String> rolled = new ArrayList<>();
    final boolean saves;
    final int damage;

    Scripted(boolean saves, int damage) {
      this.saves = saves;
      this.damage = damage;
    }

    @Override
    public int rollDamage(String roll, String damageType) {
      rolled.add(roll + " " + damageType);
      return damage;
    }

    @Override
    public boolean saveSucceeds(UUID creature, String ability, int dc) {
      return saves;
    }
  }

  private static PoisonDefinition basic(HazardEffect.OnSuccess onSuccess) {
    return new PoisonDefinition(
        "srd-5.1:basic-poison",
        PoisonDelivery.INJURY,
        "con",
        10,
        onSuccess,
        List.of(new PoisonEffect.Damage("1d4", "poison"), new PoisonEffect.Condition(POISONED)),
        3600,
        0);
  }

  @Test
  void aFailedSaveRunsTheEffectsInOrderAndTheConditionEndsOnTheGameClock() {
    var rolls = new Scripted(false, 3);

    var outcomes = Poisons.expose(basic(HazardEffect.OnSuccess.NONE), ANNA, FIRST, 1000, rolls);

    assertThat(outcomes.size()).isEqualTo(3);
    assertThat(outcomes.get(0)).isEqualTo(new PoisonOutcome.SaveRolled(ANNA, "con", 10, false));
    assertThat(outcomes.get(1))
        .isEqualTo(new PoisonOutcome.DamageDealt(ANNA, "poison", 3, 3, false));
    var applied = (PoisonOutcome.ConditionApplied) outcomes.get(2);
    assertThat(applied.instance().key()).isEqualTo(POISONED);
    assertThat(applied.instance().source()).isEqualTo(FIRST);
    assertThat(applied.instance().end()).isEqualTo(ConditionInstance.End.clock(4600));
  }

  @Test
  void aSuccessfulSaveStopsThePoisonWhenTheDataSaysNone() {
    var rolls = new Scripted(true, 3);
    var outcomes = Poisons.expose(basic(HazardEffect.OnSuccess.NONE), ANNA, FIRST, 0, rolls);

    assertThat(outcomes).isEqualTo(List.of(new PoisonOutcome.SaveRolled(ANNA, "con", 10, true)));
    assertThat(rolls.rolled.isEmpty()).isTrue();
  }

  @Test
  void aSuccessfulSaveHalvesTheDamageAndAppliesNoCondition() {
    var outcomes =
        Poisons.expose(basic(HazardEffect.OnSuccess.HALF), ANNA, FIRST, 0, new Scripted(true, 7));

    assertThat(outcomes.size()).isEqualTo(2);
    assertThat(outcomes.get(1))
        .isEqualTo(new PoisonOutcome.DamageDealt(ANNA, "poison", 7, 3, true));
  }

  @Test
  void twoPoisonsGiveTheSameConditionFromDifferentSourcesSoTheyDoNotCancel() {
    var first =
        conditionOf(
            Poisons.expose(
                basic(HazardEffect.OnSuccess.NONE), ANNA, FIRST, 0, new Scripted(false, 1)));
    var second =
        conditionOf(
            Poisons.expose(
                basic(HazardEffect.OnSuccess.NONE), ANNA, SECOND, 600, new Scripted(false, 1)));

    assertThat(first.key()).isEqualTo(second.key());
    assertThat(first.sameSource(second)).isFalse();
    assertThat(first.sameSource(first)).isTrue();
    assertThat(first.end()).isEqualTo(ConditionInstance.End.clock(3600));
    assertThat(second.end()).isEqualTo(ConditionInstance.End.clock(4200));
  }

  @Test
  void aPoisonWithADelayOnlySetsATimerAndRollsNothing() {
    var midnight =
        new PoisonDefinition(
            "srd-5.1:midnight-tears",
            PoisonDelivery.INGESTED,
            "con",
            17,
            HazardEffect.OnSuccess.NONE,
            List.of(new PoisonEffect.Damage("9d6", "poison")),
            0,
            7200);
    var rolls = new Scripted(false, 31);

    var outcomes = Poisons.expose(midnight, ANNA, FIRST, 1000, rolls);

    assertThat(outcomes).isEqualTo(List.of(new PoisonOutcome.TimerSet(ANNA, FIRST, 8200)));
    assertThat(rolls.rolled.isEmpty()).isTrue();
  }

  @Test
  void whenTheTimerFiresTheSaveAndTheEffectsHappenAtThatTime() {
    var delayed =
        new PoisonDefinition(
            "srd-5.1:slow",
            PoisonDelivery.INGESTED,
            "con",
            12,
            HazardEffect.OnSuccess.NONE,
            List.of(new PoisonEffect.Condition(POISONED)),
            600,
            3600);

    var outcomes = Poisons.timerFires(delayed, ANNA, FIRST, 5000, new Scripted(false, 0));

    var applied = (PoisonOutcome.ConditionApplied) outcomes.get(1);
    assertThat(applied.instance().end()).isEqualTo(ConditionInstance.End.clock(5600));
    assertThat(applied.instance().source()).isEqualTo(FIRST);
  }

  @Test
  void theSameRollsGiveTheSameOutcomesOnAReplay() {
    var again =
        Poisons.expose(basic(HazardEffect.OnSuccess.HALF), ANNA, FIRST, 50, new Scripted(false, 4));
    var first =
        Poisons.expose(basic(HazardEffect.OnSuccess.HALF), ANNA, FIRST, 50, new Scripted(false, 4));

    assertThat(again).isEqualTo(first);
  }

  @Test
  void theDeliveryIsKeptOnTheDefinition() {
    assertThat(basic(HazardEffect.OnSuccess.NONE).delivery()).isEqualTo(PoisonDelivery.INJURY);
  }

  @Test
  void anIncompletePoisonIsRejected() {
    var damage = List.<PoisonEffect>of(new PoisonEffect.Damage("1d4", "poison"));
    var condition = List.<PoisonEffect>of(new PoisonEffect.Condition(POISONED));
    assertThatThrownBy(
            () ->
                new PoisonDefinition(
                    "k",
                    PoisonDelivery.INJURY,
                    "con",
                    10,
                    HazardEffect.OnSuccess.NONE,
                    List.of(),
                    0,
                    0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new PoisonDefinition(
                    "k",
                    PoisonDelivery.INJURY,
                    "con",
                    0,
                    HazardEffect.OnSuccess.NONE,
                    damage,
                    0,
                    0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new PoisonDefinition(
                    "k",
                    PoisonDelivery.INJURY,
                    "con",
                    10,
                    HazardEffect.OnSuccess.NONE,
                    condition,
                    0,
                    0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PoisonEffect.Condition(" "))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static ConditionInstance conditionOf(List<PoisonOutcome> outcomes) {
    for (var outcome : outcomes) {
      if (outcome instanceof PoisonOutcome.ConditionApplied applied) return applied.instance();
    }
    throw new AssertionError("No condition was applied");
  }
}
