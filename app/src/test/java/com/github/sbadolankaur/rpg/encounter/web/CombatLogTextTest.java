package com.github.sbadolankaur.rpg.encounter.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore.Event;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CombatLogTextTest {
  private static final UUID GOBLIN = UUID.randomUUID();
  private static final UUID ARIA = UUID.randomUUID();
  private static final Map<UUID, String> NAMES = Map.of(GOBLIN, "Goblin", ARIA, "Aria");
  private final CombatLogText text = new CombatLogText();

  private static Event event(String type, String json) {
    return new Event(
        UUID.randomUUID(), 1, 0, 1, type, "DM", JsonMapper.builder().build().readTree(json), null);
  }

  @Test
  void anAttackNamesWhoHitWhomWithWhat() {
    var attack =
        event(
            "AttackResolved",
            "{\"hit\":true,\"critical\":false,\"weapon\":\"srd-5.1:goblin-attack-0\",\"actorId\":\""
                + GOBLIN
                + "\",\"targetId\":\""
                + ARIA
                + "\"}");
    assertThat(text.line(attack, NAMES))
        .isEqualTo("Goblin attacked Aria with goblin attack: a hit.");
  }

  @Test
  void damageSaysHowMuchAndWhereThatLeavesTheCreature() {
    var damage =
        event(
            "DamageTaken",
            "{\"targetId\":\""
                + ARIA
                + "\",\"damage\":{\"slashing\":8},\"hitPointsLost\":4,\"state\":\"DYING\"}");
    assertThat(text.line(damage, NAMES))
        .isEqualTo("Aria took 8 slashing damage, losing 4 hit points and is now dying.");
  }

  @Test
  void aDieAndADeathSaveAreReadable() {
    var roll =
        event(
            "DiceRolled",
            "{\"roll\":{\"terms\":[{\"sign\":1,\"subtotal\":17,\"dice\":[{\"value\":17}]},"
                + "{\"sign\":1,\"subtotal\":4,\"dice\":[]}]}}");
    assertThat(text.line(roll, NAMES)).isEqualTo("Rolled 21 (the die showed 17).");
    var save =
        event(
            "DeathSaveResolved",
            "{\"combatantId\":\"" + ARIA + "\",\"health\":{\"successes\":1,\"failures\":0}}");
    assertThat(text.line(save, NAMES))
        .isEqualTo("Aria rolled a death save: 1 success, 0 failures.");
  }

  @Test
  void theLatestOutcomeStopsAtTheTurnBoundaryAndReadsOldestFirst() {
    var turn = event("TurnStarted", "{\"combatantId\":\"" + ARIA + "\"}");
    var hit =
        event(
            "AttackResolved",
            "{\"hit\":false,\"critical\":false,\"actorId\":\""
                + ARIA
                + "\",\"targetId\":\""
                + GOBLIN
                + "\"}");
    var dmg =
        event(
            "DamageTaken",
            "{\"targetId\":\""
                + GOBLIN
                + "\",\"damage\":{},\"hitPointsLost\":0,\"state\":\"healthy\"}");
    assertThat(text.latest(List.of(dmg, hit, turn, hit), NAMES))
        .containsExactly(
            "Aria attacked Goblin: a miss.", "Goblin took damage, losing 0 hit points.");
  }

  @Test
  void theResultLineKeepsTheSentencesWhenBookkeepingEntriesFollowThem() {
    var attack =
        event(
            "AttackResolved",
            "{\"hit\":true,\"critical\":false,\"actorId\":\""
                + GOBLIN
                + "\",\"targetId\":\""
                + ARIA
                + "\"}");
    var damage =
        event(
            "DamageTaken",
            "{\"targetId\":\""
                + ARIA
                + "\",\"damage\":{\"slashing\":6},\"hitPointsLost\":6,\"state\":\"ALIVE\"}");
    var cover = event("CoverApplied", "{}");
    var lost = event("HitPointsLost", "{}");
    var changed = event("OwnHitPointsChanged", "{}");
    assertThat(text.latest(List.of(changed, lost, cover, damage, attack), NAMES))
        .containsExactly(
            "Goblin attacked Aria: a hit.", "Aria took 6 slashing damage, losing 6 hit points.");
  }

  @Test
  void aCreatureThatIsStillStandingIsNotAnnouncedAsAlive() {
    var damage =
        event(
            "DamageTaken",
            "{\"targetId\":\""
                + GOBLIN
                + "\",\"damage\":{\"acid\":6},\"hitPointsLost\":6,\"state\":\"ALIVE\"}");
    assertThat(text.line(damage, NAMES))
        .isEqualTo("Goblin took 6 acid damage, losing 6 hit points.");
  }

  @Test
  void effectsDescribeResolvedDamageHealingAndMissesWithoutAnnotatingCorrections() {
    String target = "\"targetId\":\"" + ARIA + "\"";
    assertThat(
            text.effect(
                event(
                    "DamageTaken",
                    "{"
                        + target
                        + ",\"damage\":{\"slashing\":8,\"radiant\":2},\"critical\":true}")))
        .isEqualTo(new CombatLogText.Effect("damage", 10, ARIA.toString(), true));
    assertThat(text.effect(event("HitPointsRegained", "{" + target + ",\"amount\":3}")))
        .isEqualTo(new CombatLogText.Effect("heal", 3, ARIA.toString(), false));
    assertThat(text.effect(event("AttackResolved", "{" + target + ",\"hit\":false}")))
        .isEqualTo(new CombatLogText.Effect("miss", null, ARIA.toString(), false));
    assertThat(text.effect(event("SpellAttackCover", "{" + target + ",\"hit\":false}")))
        .isEqualTo(new CombatLogText.Effect("miss", null, ARIA.toString(), false));
    assertThat(text.effect(event("CorrectionApplied", "{" + target + ",\"amount\":3}"))).isNull();
    assertThat(text.effect(event("AttackResolved", "{" + target + ",\"hit\":true}"))).isNull();
  }

  @Test
  void anUnknownIdIsNamedSomeoneNotShownAsAnId() {
    var turn = event("TurnStarted", "{\"combatantId\":\"" + UUID.randomUUID() + "\"}");
    assertThat(text.line(turn, NAMES)).isEqualTo("Someone's turn begins.");
  }
}
