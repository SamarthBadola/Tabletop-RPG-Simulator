package com.github.sbadolankaur.rpg.engine.affliction;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.affliction.Affliction.Kind;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction.State;
import com.github.sbadolankaur.rpg.engine.affliction.AfflictionEffect.TriggerAction;
import com.github.sbadolankaur.rpg.engine.affliction.AfflictionEffect.TriggerPoint;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * T-97: a condition, a modifier, a trigger and a flag, and the source tag of each (RS-MAD-008 to
 * 011).
 */
class AfflictionEffectsTest {
  private static final UUID ANNA = new UUID(0, 1);
  private static final UUID FIRST = new UUID(0, 11);
  private static final UUID SECOND = new UUID(0, 12);
  private static final String STUNNED = "srd-5.1:stunned";
  private static final String PARALYZED = "srd-5.1:paralyzed";

  private static AfflictionDefinition stunned() {
    return new AfflictionDefinition("stunned", List.of(new AfflictionEffect.Condition(STUNNED)));
  }

  private static AfflictionDefinition paralysis() {
    return new AfflictionDefinition(
        "paralyzed",
        List.of(
            new AfflictionEffect.Condition(PARALYZED),
            new AfflictionEffect.Trigger(
                TriggerPoint.AFTER_DAMAGE_TAKEN, new TriggerAction.EndInstance())));
  }

  private static AfflictionDefinition hallucinations() {
    return new AfflictionDefinition(
        "hallucinations",
        List.of(
            new AfflictionEffect.Modifier(
                List.of(
                    new AdvantageSources.Source(
                        "Madness: hallucinations",
                        RollMode.DISADVANTAGE,
                        RollKind.ABILITY_CHECK,
                        null,
                        Set.of()))),
            new AfflictionEffect.Flag("The creature sees things that are not there.")));
  }

  private static AfflictionDefinition paranoia() {
    return new AfflictionDefinition(
        "paranoia",
        List.of(
            new AfflictionEffect.Modifier(
                List.of(
                    check("Madness: paranoia", Ability.WIS),
                    check("Madness: paranoia", Ability.CHA)))));
  }

  private static AdvantageSources.Source check(String label, Ability ability) {
    return new AdvantageSources.Source(
        label, RollMode.DISADVANTAGE, RollKind.ABILITY_CHECK, ability, Set.of());
  }

  private static AfflictionDefinition tremors() {
    return new AfflictionDefinition(
        "tremors",
        List.of(
            new AfflictionEffect.Modifier(
                List.of(
                    check("Madness: tremors", Ability.STR),
                    check("Madness: tremors", Ability.DEX),
                    new AdvantageSources.Source(
                        "Madness: tremors",
                        RollMode.DISADVANTAGE,
                        RollKind.SAVING_THROW,
                        Ability.STR,
                        Set.of()),
                    new AdvantageSources.Source(
                        "Madness: tremors",
                        RollMode.DISADVANTAGE,
                        RollKind.SAVING_THROW,
                        Ability.DEX,
                        Set.of()),
                    new AdvantageSources.Source(
                        "Madness: tremors",
                        RollMode.DISADVANTAGE,
                        RollKind.ATTACK,
                        Ability.STR,
                        Set.of()),
                    new AdvantageSources.Source(
                        "Madness: tremors",
                        RollMode.DISADVANTAGE,
                        RollKind.ATTACK,
                        Ability.DEX,
                        Set.of())))));
  }

  private static AfflictionDefinition anchor() {
    return new AfflictionDefinition(
        "anchor",
        List.of(
            new AfflictionEffect.Modifier(
                List.of(
                    new AdvantageSources.Source(
                        "Madness: attachment",
                        RollMode.DISADVANTAGE,
                        RollKind.ATTACK,
                        null,
                        Set.of("anchorFar"))))));
  }

  private static AfflictionDefinition confusion() {
    return new AfflictionDefinition(
        "confusion",
        List.of(
            new AfflictionEffect.Trigger(
                TriggerPoint.AFTER_DAMAGE_TAKEN,
                new TriggerAction.SaveOrEffect("wis", 15, "srd-5.1:confusion", 60))));
  }

  private static final Map<String, AfflictionDefinition> DEFINITIONS =
      Map.of(
          "stunned", stunned(),
          "paralyzed", paralysis(),
          "hallucinations", hallucinations(),
          "paranoia", paranoia(),
          "tremors", tremors(),
          "anchor", anchor(),
          "confusion", confusion());

  private static Affliction instance(UUID id, String definition, Long duration) {
    return Afflictions.start(
        id, ANNA, Kind.MADNESS_SHORT, new UUID(0, 99), definition, 0, duration);
  }

  @Test
  void aConditionCarriesTheInstanceAsItsSourceAndItsEndOnTheClock() {
    var conditions =
        AfflictionEffects.conditions(List.of(instance(FIRST, "stunned", 600L)), DEFINITIONS::get);

    assertThat(conditions)
        .isEqualTo(
            List.of(new ConditionInstance(STUNNED, FIRST, ConditionInstance.End.clock(600))));
  }

  @Test
  void anInstanceWithNoEndGivesAConditionUntilItIsDispelled() {
    var indefinite = instance(FIRST, "stunned", null);

    assertThat(AfflictionEffects.conditions(List.of(indefinite), DEFINITIONS::get).getFirst().end())
        .isEqualTo(ConditionInstance.End.untilDispelled());
  }

  @Test
  void twoInstancesGivingOneConditionLeaveItUntilTheLastEnds() {
    var one = instance(FIRST, "stunned", 600L);
    var two = instance(SECOND, "stunned", 900L);
    var both = List.of(one, two);

    assertThat(AfflictionEffects.conditions(both, DEFINITIONS::get).size()).isEqualTo(2);
    assertThat(AfflictionEffects.conditionKeys(both, DEFINITIONS::get)).isEqualTo(Set.of(STUNNED));

    var firstEnded = List.of(Afflictions.endByDm(one, 100), two);
    assertThat(AfflictionEffects.conditionKeys(firstEnded, DEFINITIONS::get))
        .isEqualTo(Set.of(STUNNED));
    var bothEnded = List.of(Afflictions.endByDm(one, 100), Afflictions.endByDm(two, 100));
    assertThat(AfflictionEffects.conditionKeys(bothEnded, DEFINITIONS::get)).isEqualTo(Set.of());
  }

  @Test
  void endingAnInstanceRemovesExactlyItsOwnEffects() {
    var stun = instance(FIRST, "stunned", 600L);
    var paralysis = instance(SECOND, "paralyzed", 600L);

    var after = List.of(Afflictions.endByDm(stun, 50), paralysis);
    var conditions = AfflictionEffects.conditions(after, DEFINITIONS::get);

    assertThat(conditions.size()).isEqualTo(1);
    assertThat(conditions.getFirst().key()).isEqualTo(PARALYZED);
    assertThat(conditions.getFirst().source()).isEqualTo(SECOND);
  }

  @Test
  void aSuppressedInstanceHasNoEffectsAndComesBackWithItsEffects() {
    var stun = instance(FIRST, "stunned", 600L);
    var calm = Afflictions.suppress(stun, 100);

    assertThat(AfflictionEffects.conditions(List.of(calm), DEFINITIONS::get).isEmpty()).isTrue();
    assertThat(AfflictionEffects.modifiers(List.of(calm), DEFINITIONS::get).isEmpty()).isTrue();
    var back = Afflictions.resume(calm, 200);
    assertThat(AfflictionEffects.conditionKeys(List.of(back), DEFINITIONS::get))
        .isEqualTo(Set.of(STUNNED));
  }

  @Test
  void anEndedInstanceHasNoEffects() {
    var done = Afflictions.endByDm(instance(FIRST, "stunned", 600L), 10);

    assertThat(AfflictionEffects.conditions(List.of(done), DEFINITIONS::get).isEmpty()).isTrue();
  }

  @Test
  void paralysisEndsWhenTheCreatureTakesDamageWithTheReasonDamaged() {
    var paralyzed = instance(FIRST, "paralyzed", 600L);

    var result = AfflictionEffects.onDamageTaken(List.of(paralyzed), DEFINITIONS::get, 123);
    var ended = result.afflictions().getFirst();

    assertThat(ended.state()).isEqualTo(State.ENDED);
    assertThat(ended.endReason()).isEqualTo("DAMAGED");
    assertThat(ended.endedAt()).isEqualTo(123L);
    assertThat(AfflictionEffects.conditions(result.afflictions(), DEFINITIONS::get).isEmpty())
        .isTrue();
  }

  @Test
  void aSuppressedInstanceDoesNotRunItsTriggers() {
    var calm = Afflictions.suppress(instance(FIRST, "paralyzed", 600L), 5);

    var result = AfflictionEffects.onDamageTaken(List.of(calm), DEFINITIONS::get, 50);

    assertThat(result.afflictions().getFirst().state()).isEqualTo(State.SUPPRESSED);
  }

  @Test
  void aTriggerCanAskForASaveWithoutEndingTheInstance() {
    var madness = instance(FIRST, "confusion", 36000L);

    var result = AfflictionEffects.onDamageTaken(List.of(madness), DEFINITIONS::get, 77);

    assertThat(result.afflictions().getFirst().state()).isEqualTo(State.ACTIVE);
    assertThat(result.requests())
        .isEqualTo(
            List.of(
                new AfflictionEffects.SaveRequest(
                    FIRST, ANNA, "wis", 15, "srd-5.1:confusion", 60)));
  }

  @Test
  void anInstanceWithoutTriggersIsUnchangedByDamage() {
    var stun = instance(FIRST, "stunned", 600L);

    var result = AfflictionEffects.onDamageTaken(List.of(stun), DEFINITIONS::get, 9);

    assertThat(result.afflictions()).isEqualTo(List.of(stun));
    assertThat(result.requests().isEmpty()).isTrue();
  }

  @Test
  void aModifierGivesDisadvantageOnTheRollsItsScopeNames() {
    var madness = instance(FIRST, "hallucinations", 600L);
    var sources = sourcesOf(List.of(madness));

    var check = AdvantageSources.resolve(sources, RollKind.ABILITY_CHECK, Ability.INT, Set.of());
    assertThat(check.mode()).isEqualTo(RollMode.DISADVANTAGE);
    assertThat(check.disadvantages()).isEqualTo(List.of("Madness: hallucinations"));
    var attack = AdvantageSources.resolve(sources, RollKind.ATTACK, Ability.STR, Set.of());
    assertThat(attack.mode()).isEqualTo(RollMode.NORMAL);
  }

  @Test
  void paranoiaTouchesOnlyWisdomAndCharismaChecks() {
    var sources = sourcesOf(List.of(instance(FIRST, "paranoia", 600L)));

    assertThat(
            AdvantageSources.resolve(sources, RollKind.ABILITY_CHECK, Ability.WIS, Set.of()).mode())
        .isEqualTo(RollMode.DISADVANTAGE);
    assertThat(
            AdvantageSources.resolve(sources, RollKind.ABILITY_CHECK, Ability.CHA, Set.of()).mode())
        .isEqualTo(RollMode.DISADVANTAGE);
    assertThat(
            AdvantageSources.resolve(sources, RollKind.ABILITY_CHECK, Ability.STR, Set.of()).mode())
        .isEqualTo(RollMode.NORMAL);
  }

  @Test
  void tremorsTouchStrengthAndDexterityChecksSavesAndAttacksOnly() {
    var sources = sourcesOf(List.of(instance(FIRST, "tremors", 600L)));

    for (var ability : List.of(Ability.STR, Ability.DEX)) {
      for (var kind : RollKind.values()) {
        var expected =
            switch (kind) {
              case ATTACK, ABILITY_CHECK, SAVING_THROW -> RollMode.DISADVANTAGE;
              case DAMAGE, INITIATIVE, DEATH_SAVE -> RollMode.NORMAL;
            };
        assertThat(AdvantageSources.resolve(sources, kind, ability, Set.of()).mode())
            .isEqualTo(expected);
      }
    }
    assertThat(
            AdvantageSources.resolve(sources, RollKind.SAVING_THROW, Ability.WIS, Set.of()).mode())
        .isEqualTo(RollMode.NORMAL);
  }

  @Test
  void aModifierWithAConditionAppliesOnlyWhileTheDmHasSetIt() {
    var sources = sourcesOf(List.of(instance(FIRST, "anchor", 600L)));

    assertThat(AdvantageSources.resolve(sources, RollKind.ATTACK, Ability.STR, Set.of()).mode())
        .isEqualTo(RollMode.NORMAL);
    assertThat(
            AdvantageSources.resolve(sources, RollKind.ATTACK, Ability.STR, Set.of("anchorFar"))
                .mode())
        .isEqualTo(RollMode.DISADVANTAGE);
  }

  @Test
  void aModifierCarriesItsInstanceAsItsSourceTag() {
    var modifiers =
        AfflictionEffects.modifiers(
            List.of(instance(SECOND, "hallucinations", 600L)), DEFINITIONS::get);

    assertThat(modifiers.getFirst().instance()).isEqualTo(SECOND);
  }

  @Test
  void aFlagIsShownTextAndNothingElse() {
    var flags =
        AfflictionEffects.flags(List.of(instance(FIRST, "hallucinations", 600L)), DEFINITIONS::get);

    assertThat(flags)
        .isEqualTo(
            List.of(
                new AfflictionEffects.FlagText(
                    FIRST, "The creature sees things that are not there.")));
    assertThat(
            AfflictionEffects.conditions(
                    List.of(instance(FIRST, "hallucinations", 600L)), DEFINITIONS::get)
                .isEmpty())
        .isTrue();
  }

  @Test
  void anUnknownDefinitionOrNoDefinitionGivesNoEffects() {
    var noKey = Afflictions.start(FIRST, ANNA, Kind.MADNESS_SHORT, null, null, 0, 600L);
    var unknown = instance(SECOND, "no-such-row", 600L);

    assertThat(AfflictionEffects.conditions(List.of(noKey, unknown), DEFINITIONS::get).isEmpty())
        .isTrue();
  }

  private static List<AdvantageSources.Source> sourcesOf(List<Affliction> afflictions) {
    return AfflictionEffects.modifiers(afflictions, DEFINITIONS::get).stream()
        .map(AfflictionEffects.ActiveModifier::source)
        .toList();
  }
}
