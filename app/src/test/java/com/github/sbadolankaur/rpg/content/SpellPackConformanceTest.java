package com.github.sbadolankaur.rpg.content;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.content.ContentExpression;
import com.github.sbadolankaur.rpg.engine.content.ContentExpression.Type;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.engine.spell.SpellScaling;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class SpellPackConformanceTest {
  private static Map<String, SpellDefinition> spells;

  @BeforeAll
  static void load() throws Exception {
    spells =
        new PackLoader()
            .load(BundledContent.resources(), true, List.of()).definitions().stream()
                .filter(definition -> definition.kind().equals("spell"))
                .map(SpellDefinition::new)
                .collect(Collectors.toUnmodifiableMap(SpellDefinition::key, Function.identity()));
  }

  @Test
  void rulesetCuratedSpellsAllHaveTierTwoEffects() {
    var expected =
        """
        acid-splash aid animate-dead bane bless blur branding-smite burning-hands calm-emotions chill-touch counterspell
        cure-wounds dispel-magic divine-favor faerie-fire fear find-familiar fire-bolt fireball greater-restoration haste
        healing-word heroism hideous-laughter hold-person hypnotic-pattern identify invisibility
        darkness daylight lesser-restoration light lightning-bolt mage-armor magic-missile misty-step ray-of-frost
        revivify scorching-ray shatter shield-of-faith shield shocking-grasp sleep slow
        thunderwave vicious-mockery web
        """
            .strip()
            .split("\\s+");
    assertThat(
            spells.values().stream().filter(spell -> spell.tier() == 2).map(SpellDefinition::key))
        .containsExactlyInAnyOrderElementsOf(
            java.util.Arrays.stream(expected).map(key -> "srd-5.1:" + key).toList());
  }

  @Test
  void installedClassAndItemReferencesResolveForEveryBundledSpell() throws Exception {
    var content = new PackLoader().load(BundledContent.resources(), true, List.of()).definitions();
    var classes =
        content.stream()
            .filter(definition -> definition.kind().equals("class"))
            .map(definition -> definition.key())
            .collect(Collectors.toSet());
    var items =
        content.stream()
            .filter(definition -> definition.kind().equals("item"))
            .map(definition -> definition.key())
            .toList();
    for (var spell : spells.values()) {
      assertThat(classes).as(spell.key()).containsAll(spell.classes());
      var material = SpellDefinition.object(spell.section("components").get("material"));
      if (material.get("itemKeys") instanceof List<?> keys)
        assertThat(items)
            .as(spell.key())
            .containsAll(keys.stream().map(String.class::cast).toList());
    }
  }

  @Test
  void referenceOnlySpellListsAreCompleteAndTheirExclusiveSpellsLoad() {
    assertThat(spells).hasSize(268);
    assertThat(spell("eldritch-blast").classes()).containsExactly("srd-5.1:warlock");
    var expected =
        Map.of(
            "cleric", List.of(7L, 15L, 17L, 19L, 8L, 13L, 10L),
            "druid", List.of(7L, 16L, 17L, 12L, 15L, 14L, 9L),
            "ranger", List.of(0L, 11L, 11L, 9L, 4L, 2L, 0L),
            "sorcerer", List.of(14L, 17L, 21L, 20L, 10L, 11L, 9L),
            "warlock", List.of(7L, 7L, 10L, 11L, 4L, 4L, 7L));
    expected.forEach(
        (caster, levels) ->
            assertThat(
                    java.util.stream.IntStream.rangeClosed(0, 6)
                        .mapToObj(
                            level ->
                                spells.values().stream()
                                    .filter(
                                        spell ->
                                            spell.level() == level
                                                && spell.classes().contains("srd-5.1:" + caster))
                                    .count())
                        .toList())
                .as(caster)
                .isEqualTo(levels));
  }

  @Test
  void cantripsScaleAtTheThreeCharacterLevelBoundaries() {
    org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
        .isThrownBy(() -> SpellScaling.cantripDice(0));
    var dice =
        Map.of(
            "acid-splash",
            6,
            "chill-touch",
            8,
            "fire-bolt",
            10,
            "ray-of-frost",
            8,
            "shocking-grasp",
            8,
            "vicious-mockery",
            4);
    var boundaries = Map.of(1, 1, 4, 1, 5, 2, 10, 2, 11, 3, 16, 3, 17, 4, 20, 4);
    dice.forEach(
        (key, sides) ->
            boundaries.forEach(
                (level, count) ->
                    assertThat(roll(key, 0, level))
                        .as("%s at character level %d", key, level)
                        .isEqualTo(count * sides.longValue())));
  }

  @Test
  void leveledDamageAndHealingMatchTheSrdAtEveryValidSlot() {
    var expected =
        List.of(
            new DiceStep("branding-smite", 2, 2, 1, 6, 0),
            new DiceStep("burning-hands", 1, 3, 1, 6, 0),
            new DiceStep("cure-wounds", 1, 1, 1, 8, 3),
            new DiceStep("divine-favor", 1, 1, 0, 4, 0),
            new DiceStep("fireball", 3, 8, 1, 6, 0),
            new DiceStep("healing-word", 1, 1, 1, 4, 3),
            new DiceStep("lightning-bolt", 3, 8, 1, 6, 0),
            new DiceStep("magic-missile", 1, 1, 0, 4, 1),
            new DiceStep("scorching-ray", 2, 2, 0, 6, 0),
            new DiceStep("shatter", 2, 3, 1, 8, 0),
            new DiceStep("sleep", 1, 5, 2, 8, 0),
            new DiceStep("thunderwave", 1, 2, 1, 8, 0));
    for (var rule : expected) {
      for (int slot = rule.base(); slot <= 9; slot++) {
        int dice = rule.dice() + (slot - rule.base()) * rule.perSlot();
        assertThat(roll(rule.spell(), slot, 5))
            .as("%s at slot %d", rule.spell(), slot)
            .isEqualTo(dice * (long) rule.sides() + rule.fixed());
      }
    }
  }

  @Test
  void targetsDartsAndRaysScaleWithTheCastingSlot() {
    for (int slot = 1; slot <= 9; slot++) {
      assertThat(spell("bless").maximumTargets(slot)).isEqualTo(slot + 2);
      assertThat(spell("bane").maximumTargets(slot)).isEqualTo(slot + 2);
      assertThat(spell("heroism").maximumTargets(slot)).isEqualTo(slot);
      assertThat(SpellScaling.missileDarts(slot)).isEqualTo(3 + (slot - 1));
    }
    for (int slot = 2; slot <= 9; slot++) {
      assertThat(spell("hold-person").maximumTargets(slot)).isEqualTo(slot - 1);
      assertThat(spell("invisibility").maximumTargets(slot)).isEqualTo(slot - 1);
      assertThat(SpellScaling.scorchingRays(slot)).isEqualTo(3 + (slot - 2));
      assertThat(SpellScaling.aidHitPoints(slot)).isEqualTo(5 + 5 * (slot - 2));
    }
    assertThat(spell("aid").maximumTargets(9)).isEqualTo(3);
    assertThat(spell("slow").maximumTargets(9)).isEqualTo(6);
  }

  private static long roll(String key, int slot, int level) {
    var spell = spell(key);
    var values =
        Map.<String, Object>of(
            "slot_level",
            (long) slot,
            "spell_mod",
            3L,
            "cantrip_dice",
            (long) SpellScaling.cantripDice(level));
    var types = Map.of("slot_level", Type.INT, "spell_mod", Type.INT, "cantrip_dice", Type.INT);
    var effects = (List<?>) spell.definition().fields().get("effects");
    var formula =
        effects.stream()
            .map(SpellDefinition::object)
            .map(effect -> effect.get("amount"))
            .filter(String.class::isInstance)
            .map(String.class::cast)
            .findFirst()
            .orElseThrow();
    return (Long) ContentExpression.parse(formula, types).evaluate(values, bound -> bound - 1);
  }

  private static SpellDefinition spell(String key) {
    return spells.get("srd-5.1:" + key);
  }

  private record DiceStep(String spell, int base, int dice, int perSlot, int sides, int fixed) {}
}
