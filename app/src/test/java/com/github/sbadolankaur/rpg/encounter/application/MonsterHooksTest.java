package com.github.sbadolankaur.rpg.encounter.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MonsterHooksTest {
  @Test
  void readsTheTraitNamesOfADefinition() {
    var definition =
        Map.of(
            "traits",
            List.of(
                Map.of("name", "Regeneration", "text", "The troll regains 10 hit points."),
                Map.of("name", "Keen Smell", "text", "Advantage on Perception checks.")));

    assertThat(MonsterHooks.traitNames(definition)).containsExactly("Regeneration", "Keen Smell");
  }

  @Test
  void aDefinitionWithoutTraitsHasNoNames() {
    assertThat(MonsterHooks.traitNames(Map.of())).isEmpty();
    assertThat(MonsterHooks.traitNames(Map.of("traits", "none"))).isEmpty();
  }

  @Test
  void aMultiattackGivesOneSwingPerListedAttack() {
    var json = JsonMapper.builder().build();
    var owlbear =
        json.readTree(
            """
            {"actions":[{"name":"Multiattack","attacks":["Beak","Claws"]},{"name":"Beak"}]}
            """);
    var goblin = json.readTree("{\"actions\":[{\"name\":\"Scimitar\"}]}");

    assertThat(MonsterHooks.attacksPerAction(owlbear)).isEqualTo(2);
    assertThat(MonsterHooks.attacksPerAction(goblin)).isEqualTo(1);
    assertThat(MonsterHooks.attacksPerAction(json.readTree("{}"))).isEqualTo(1);
  }

  @Test
  void readsTheLegendaryPointsOfADefinition() {
    var dragon = Map.of("legendaryActions", Map.of("uses", 3, "entries", List.of()));

    assertThat(MonsterHooks.legendaryUses(dragon)).isEqualTo(3);
    assertThat(MonsterHooks.legendaryUses(Map.of())).isEqualTo(0);
    assertThat(MonsterHooks.legendaryUses(Map.of("legendaryActions", "none"))).isEqualTo(0);
  }

  @Test
  void readsTheExperiencePointsOfADefinition() {
    assertThat(MonsterHooks.xp(Map.of("challenge", Map.of("cr", 3, "xp", 700)))).isEqualTo(700);
    assertThat(MonsterHooks.xp(Map.of())).isEqualTo(0);
  }

  @Test
  void theTraitNamesAreTheOnesTheAttackReads() {
    assertThat(MonsterHooks.PACK_TACTICS).isEqualTo("Pack Tactics");
    assertThat(MonsterHooks.MARTIAL_ADVANTAGE).isEqualTo("Martial Advantage");
    assertThat(MonsterHooks.SURPRISE_ATTACK).isEqualTo("Surprise Attack");
  }

  @Test
  void readsTheRechargeAbilitiesInStatBlockOrder() {
    var definition =
        Map.of(
            "actions",
            List.of(
                Map.of("name", "Bite"),
                Map.of("name", "Fire Breath", "recharge", Map.of("threshold", 5)),
                Map.of("name", "Spit", "recharge", Map.of("threshold", 6))));
    assertThat(MonsterHooks.rechargeAbilities(definition))
        .extracting(ability -> ability.id() + ":" + ability.minimum())
        .containsExactly("Fire Breath:5", "Spit:6");
  }

  @Test
  void readsTheDailyUsesOfLegendaryResistance() {
    var definition =
        Map.of(
            "traits",
            List.of(
                Map.of("name", "Amphibious"),
                Map.of(
                    "name",
                    "Legendary Resistance",
                    "limit",
                    Map.of("per", "long_rest", "uses", "3"))));
    assertThat(MonsterHooks.resistanceUses(definition)).isEqualTo(3);
    assertThat(MonsterHooks.resistanceUses(Map.of())).isEqualTo(0);
  }
}
