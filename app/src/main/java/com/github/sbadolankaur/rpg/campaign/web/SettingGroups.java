package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.SettingRow;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Puts the forty-odd House rules into the handful of headings a DM thinks in, so the page can be
 * scanned and jumped through instead of scrolled. A setting with no heading of its own goes under
 * Other, so a new setting is never lost from the page.
 */
public final class SettingGroups {
  public record Group(String id, String title, String intro, List<SettingRow> rows) {
    public long pending() {
      return rows.stream()
          .filter(r -> r.isDefault() && "ASK_ON_FIRST_USE".equals(r.definition().tier().name()))
          .count();
    }
  }

  private static final Map<String, List<String>> KEYS = new LinkedHashMap<>();
  private static final Map<String, String> TITLES = new LinkedHashMap<>();

  static {
    group(
        "table",
        "The table",
        "ruleset",
        "distanceMetric",
        "restVariant",
        "advancement",
        "hitPointMethod",
        "monsterHp");
    group(
        "characters",
        "Characters",
        "abilityScoreGenerationMethod",
        "duplicateProficiencyReplacement",
        "feats.enabled",
        "hitDiceMethod",
        "encumbranceRule",
        "unidentifiedItems");
    group(
        "dice",
        "Dice and rolls",
        "autoOutcomeOnNat20Checks",
        "criticalDiceMode",
        "weaponDiceScope",
        "savageAttackerCriticalDice",
        "rollDecisionInfo",
        "groupInitiative");
    group(
        "combat",
        "Combat",
        "legendaryResistanceOverridesAutoFail",
        "temporaryHpAbsorbsDeathSaveFailure",
        "midCombatSurprise",
        "divineSmiteTiming",
        "auraOfProtectionStacking",
        "archeryThrown",
        "objectInteraction",
        "armorChangeInEncounter",
        "ammunitionRecovery",
        "flanking");
    group(
        "spells",
        "Spells",
        "bonusActionSpellRule",
        "counterspellInfo",
        "missileDamageSources",
        "missileRoll",
        "areaCoverageRule",
        "counteredConcentration",
        "componentEnforcement");
    group(
        "map",
        "Map, light and vision",
        "visionModel",
        "diagonalCornerCutting",
        "coverMethod",
        "lightingMode",
        "fallDescentPerRound");
    group(
        "time",
        "Rests and time",
        "interruptedLongRestGivesShortRest",
        "roundAdvanceSeconds",
        "shortRestMinutes",
        "longRestMinutes",
        "longRestIntervalHours",
        "startTimeOfDay",
        "dawnTime");
  }

  private SettingGroups() {}

  private static void group(String id, String title, String... keys) {
    KEYS.put(id, List.of(keys));
    TITLES.put(id, title);
  }

  /** The groups in reading order, each with its settings in the order of the registry. */
  static List<Group> of(List<SettingRow> rows) {
    Map<String, List<SettingRow>> by = new LinkedHashMap<>();
    TITLES.keySet().forEach(id -> by.put(id, new ArrayList<>()));
    List<SettingRow> other = new ArrayList<>();
    for (SettingRow row : rows) {
      String id =
          KEYS.entrySet().stream()
              .filter(e -> e.getValue().contains(row.definition().key()))
              .map(Map.Entry::getKey)
              .findFirst()
              .orElse(null);
      (id == null ? other : by.get(id)).add(row);
    }
    List<Group> groups = new ArrayList<>();
    by.forEach(
        (id, list) -> {
          if (!list.isEmpty()) groups.add(new Group(id, TITLES.get(id), "", list));
        });
    if (!other.isEmpty()) groups.add(new Group("other", "Other", "", other));
    return groups;
  }
}
