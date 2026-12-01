package com.github.sbadolankaur.rpg.campaign.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SettingsRegistryTest {
  @Test
  void everyDefinitionHasAValidDefaultAndUniqueKey() {
    assertThat(SettingsRegistry.all())
        .extracting(SettingsRegistry.Definition::key)
        .doesNotHaveDuplicates();
    for (var definition : SettingsRegistry.all()) {
      assertThat(definition.parse(definition.defaultValue().toString()))
          .isEqualTo(definition.defaultValue());
      assertThat(definition.explanation()).isNotBlank();
    }
    assertThat(SettingsRegistry.WIZARD_KEYS.stream().map(SettingsRegistry::require))
        .allMatch(definition -> definition.tier() == SettingsRegistry.Tier.STRUCTURAL);
  }

  @Test
  void stepNineReactionSnapshotsKeepRecordedValuesAndGainSpellDefaults() {
    var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
    var campaignSettings = new CampaignSettings(null, null, null, mapper);
    var prior = mapper.createObjectNode();
    for (var definition : SettingsRegistry.all()) {
      prior.set(definition.key(), mapper.valueToTree(definition.defaultValue()));
    }
    prior.remove(
        java.util.List.of(
            "bonusActionSpellRule",
            "counterspellInfo",
            "missileDamageSources",
            "missileRoll",
            "areaCoverageRule",
            "counteredConcentration",
            "componentEnforcement"));
    prior.put("divineSmiteTiming", "BEFORE_ATTACK");

    var pinned = campaignSettings.pinned(prior);
    assertThat(pinned.value("divineSmiteTiming")).isEqualTo("BEFORE_ATTACK");
    assertThat(pinned.value("bonusActionSpellRule")).isEqualTo("OWN_TURN");
    assertThat(pinned.value("counterspellInfo")).isEqualTo("ALERT");
    assertThat(pinned.value("missileDamageSources")).isEqualTo("PER_DART");
    assertThat(pinned.value("missileRoll")).isEqualTo("PER_DART");
    assertThat(pinned.value("areaCoverageRule")).isEqualTo("HALF_ALL");
    assertThat(pinned.value("counteredConcentration")).isEqualTo("ENDS_OLD");
    assertThat(pinned.value("componentEnforcement")).isEqualTo("CONDITIONS_AND_COSTS");
    assertThat(SettingsRegistry.require("areaCoverageRule").tier())
        .isEqualTo(SettingsRegistry.Tier.ASK_ON_FIRST_USE);
    assertThat(SettingsRegistry.require("componentEnforcement").tier())
        .isEqualTo(SettingsRegistry.Tier.SILENT);
  }

  @Test
  void valuesKeepTheirTypesAndUnrecognizedSettingsAreRejected() {
    assertThat(SettingsRegistry.require("roundAdvanceSeconds").parse("0")).isEqualTo(0L);
    assertThat(SettingsRegistry.require("feats.enabled").parse("false")).isEqualTo(false);
    assertThatThrownBy(() -> SettingsRegistry.require("dawnTime").parse("24:00"))
        .isInstanceOf(CampaignException.class);
    assertThatThrownBy(() -> SettingsRegistry.require("roundAdvanceSeconds").parse("-1"))
        .isInstanceOf(CampaignException.class);
    assertThatThrownBy(() -> SettingsRegistry.require("campaignId"))
        .isInstanceOf(CampaignException.class);
  }

  @Test
  void theEquipmentSettingsExistWithTheSpecDefaults() {
    assertThat(SettingsRegistry.require("encumbranceRule").defaultValue()).isEqualTo("OFF");
    assertThat(SettingsRegistry.require("encumbranceRule").tier())
        .isEqualTo(SettingsRegistry.Tier.STRUCTURAL);
    assertThat(SettingsRegistry.require("objectInteraction").defaultValue())
        .isEqualTo("ONE_PER_TURN");
    assertThat(SettingsRegistry.require("armorChangeInEncounter").defaultValue())
        .isEqualTo("BLOCKED");
    assertThat(SettingsRegistry.require("ammunitionRecovery").defaultValue()).isEqualTo("HALF");
    assertThat(SettingsRegistry.require("unidentifiedItems").defaultValue()).isEqualTo("HIDDEN");
    assertThat(SettingsRegistry.require("ammunitionRecovery").parse("NONE")).isEqualTo("NONE");
    assertThatThrownBy(() -> SettingsRegistry.require("unidentifiedItems").parse("MAYBE"))
        .isInstanceOf(CampaignException.class);
  }

  @Test
  void environmentSettingsHaveTheDefaultsAndTiersOfPartH() {
    assertThat(CampaignSettings.available("lightingMode")).isTrue();
    assertThat(CampaignSettings.available("coverMethod")).isFalse();
    assertThat(CampaignSettings.available("flanking")).isFalse();
    assertThat(CampaignSettings.available("fallDescentPerRound")).isFalse();

    var lighting = SettingsRegistry.require("lightingMode");
    assertThat(lighting.defaultValue()).isEqualTo("DM_ONLY");
    assertThat(lighting.tier()).isEqualTo(SettingsRegistry.Tier.STRUCTURAL);
    assertThat(lighting.options().keySet().size()).isEqualTo(1);
    assertThatThrownBy(() -> lighting.parse("AUTOMATIC")).isInstanceOf(CampaignException.class);

    var cover = SettingsRegistry.require("coverMethod");
    assertThat(cover.defaultValue()).isEqualTo("CORNERS");
    assertThat(cover.tier()).isEqualTo(SettingsRegistry.Tier.ASK_ON_FIRST_USE);
    assertThat(cover.parse("CENTERS")).isEqualTo("CENTERS");
    assertThatThrownBy(() -> cover.parse("EDGES")).isInstanceOf(CampaignException.class);

    var flanking = SettingsRegistry.require("flanking");
    assertThat(flanking.defaultValue()).isEqualTo("OFF");
    assertThat(flanking.tier()).isEqualTo(SettingsRegistry.Tier.STRUCTURAL);
    assertThat(flanking.parse("ADVANTAGE")).isEqualTo("ADVANTAGE");

    var fall = SettingsRegistry.require("fallDescentPerRound");
    assertThat(fall.defaultValue()).isEqualTo(500L);
    assertThat(fall.tier()).isEqualTo(SettingsRegistry.Tier.ASK_ON_FIRST_USE);
    assertThat(fall.parse("0")).isEqualTo(0L);
    assertThatThrownBy(() -> fall.parse("-1")).isInstanceOf(CampaignException.class);
    assertThatThrownBy(() -> fall.parse("fast")).isInstanceOf(CampaignException.class);
  }
}
