package com.github.sbadolankaur.rpg.engine.hazard;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.fall.Fall;
import com.github.sbadolankaur.rpg.engine.fall.FallState;
import com.github.sbadolankaur.rpg.engine.hazard.HazardEffect.OnSuccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-91: a simple trap, a pit and the order of the effects (RS-ENV-042, RS-ENV-048). */
class HazardResolverTest {
  private static final UUID ANNA = new UUID(0, 1);
  private static final UUID BORIS = new UUID(0, 2);

  /** Fixed answers: the damage to roll, and the creatures that fail their saves. */
  private static final class Scripted implements HazardRolls {
    final List<String> damageRolls = new ArrayList<>();
    final List<Integer> damage;
    final Set<UUID> failing;

    Scripted(List<Integer> damage, Set<UUID> failing) {
      this.damage = damage;
      this.failing = failing;
    }

    @Override
    public int rollDamage(String roll, String damageType) {
      damageRolls.add(roll + " " + damageType);
      return damage.get(damageRolls.size() - 1);
    }

    @Override
    public boolean saveSucceeds(UUID creature, String ability, int dc) {
      return !failing.contains(creature);
    }
  }

  private static HazardDefinition trap(boolean resets, HazardEffect... effects) {
    return new HazardDefinition(
        "srd-5.1:test-trap", TriggerKind.DM, true, resets, false, List.of(effects));
  }

  private static List<HazardOutcome> run(
      HazardDefinition trap, List<UUID> targets, Scripted rolls) {
    var next = new long[] {100};
    return HazardResolver.resolve(
        trap, targets, rolls, () -> new UUID(0, ++next[0]), "srd-5.1:test-trap");
  }

  @Test
  void aSaveTrapDamagesOnlyTheCreaturesThatFail() {
    var roof =
        trap(
            false,
            new HazardEffect.Save(
                "dex",
                15,
                OnSuccess.NONE,
                List.of(new HazardEffect.Damage("2d10", "bludgeoning"))));
    var rolls = new Scripted(List.of(11), Set.of(BORIS));

    var outcomes = run(roof, List.of(ANNA, BORIS), rolls);

    assertThat(outcomes)
        .isEqualTo(
            List.of(
                new HazardOutcome.SaveRolled(ANNA, "dex", 15, true),
                new HazardOutcome.SaveRolled(BORIS, "dex", 15, false),
                new HazardOutcome.DamageDealt(BORIS, "bludgeoning", 11, 11, false)));
    assertThat(rolls.damageRolls.size()).isEqualTo(1);
  }

  @Test
  void aSuccessfulSaveTakesHalfRoundedDownWhenTheDataSaysSo() {
    var darts =
        trap(
            false,
            new HazardEffect.Save(
                "dex", 13, OnSuccess.HALF, List.of(new HazardEffect.Damage("2d6", "poison"))));
    var outcomes = run(darts, List.of(ANNA, BORIS), new Scripted(List.of(11), Set.of(BORIS)));

    assertThat(outcomes.get(2))
        .isEqualTo(new HazardOutcome.DamageDealt(ANNA, "poison", 11, 5, true));
    assertThat(outcomes.get(3))
        .isEqualTo(new HazardOutcome.DamageDealt(BORIS, "poison", 11, 11, false));
  }

  @Test
  void effectsRunInTheOrderOfTheDataAndEachDamageIsRolledOnceForEveryone() {
    var statue =
        trap(
            true,
            new HazardEffect.Damage("2d6", "fire"),
            new HazardEffect.Damage("1d4", "bludgeoning"));
    var rolls = new Scripted(List.of(7, 3), Set.of());

    var outcomes = run(statue, List.of(ANNA, BORIS), rolls);

    assertThat(rolls.damageRolls).isEqualTo(List.of("2d6 fire", "1d4 bludgeoning"));
    assertThat(outcomes.size()).isEqualTo(4);
    assertThat(outcomes.get(0)).isEqualTo(new HazardOutcome.DamageDealt(ANNA, "fire", 7, 7, false));
    assertThat(outcomes.get(1))
        .isEqualTo(new HazardOutcome.DamageDealt(BORIS, "fire", 7, 7, false));
    assertThat(outcomes.get(2))
        .isEqualTo(new HazardOutcome.DamageDealt(ANNA, "bludgeoning", 3, 3, false));
  }

  @Test
  void aPitStartsAFallAndAddsItsOwnDamageRolledSeparately() {
    var spikedPit =
        trap(false, new HazardEffect.StartFall(25), new HazardEffect.Damage("2d6", "piercing"));
    var rolls = new Scripted(List.of(8), Set.of());

    var outcomes = run(spikedPit, List.of(ANNA), rolls);

    Fall fall = ((HazardOutcome.FallBegan) outcomes.get(0)).fall();
    assertThat(fall.creature()).isEqualTo(ANNA);
    assertThat(fall.distanceFeet()).isEqualTo(20);
    assertThat(fall.state()).isEqualTo(FallState.PENDING);
    assertThat(fall.cause()).isEqualTo("srd-5.1:test-trap");
    assertThat(outcomes.get(1))
        .isEqualTo(new HazardOutcome.DamageDealt(ANNA, "piercing", 8, 8, false));
    assertThat(rolls.damageRolls).isEqualTo(List.of("2d6 piercing"));
  }

  @Test
  void aFallOnlyStartsForACreatureThatFailsItsSaveNotForOneThatHalvesTheDamage() {
    var hiddenPit =
        trap(
            false,
            new HazardEffect.Save(
                "dex", 12, OnSuccess.HALF, List.of(new HazardEffect.StartFall(10))));
    var outcomes = run(hiddenPit, List.of(ANNA, BORIS), new Scripted(List.of(), Set.of(BORIS)));

    assertThat(outcomes.size()).isEqualTo(3);
    var fall = ((HazardOutcome.FallBegan) outcomes.get(2)).fall();
    assertThat(fall.creature()).isEqualTo(BORIS);
    assertThat(fall.id()).isEqualTo(new UUID(0, 101));
  }

  @Test
  void nobodyInTheAreaMeansNoDiceAndNoOutcome() {
    var rolls = new Scripted(List.of(), Set.of());
    var outcomes = run(trap(false, new HazardEffect.Damage("2d6", "fire")), List.of(), rolls);

    assertThat(outcomes.isEmpty()).isTrue();
    assertThat(rolls.damageRolls.isEmpty()).isTrue();
  }

  @Test
  void theSameRollsGiveTheSameOutcomesOnAReplay() {
    var net =
        trap(
            false,
            new HazardEffect.Save(
                "dex", 10, OnSuccess.NONE, List.of(new HazardEffect.Damage("1d6", "bludgeoning"))));
    var first = run(net, List.of(ANNA, BORIS), new Scripted(List.of(4), Set.of(ANNA)));
    var again = run(net, List.of(ANNA, BORIS), new Scripted(List.of(4), Set.of(ANNA)));

    assertThat(again).isEqualTo(first);
  }
}
