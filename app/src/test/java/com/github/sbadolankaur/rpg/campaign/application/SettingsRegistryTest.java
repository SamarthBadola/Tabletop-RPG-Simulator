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
  void monsterSettingsDefaultToAveragesAndAutoFailOverride() {
    var hp = SettingsRegistry.require("monsterHp");
    assertThat(hp.defaultValue()).isEqualTo("AVERAGE");
    assertThat(hp.tier()).isEqualTo(SettingsRegistry.Tier.STRUCTURAL);
    assertThat(hp.parse("ROLLED")).isEqualTo("ROLLED");
    assertThatThrownBy(() -> hp.parse("MAX")).isInstanceOf(CampaignException.class);
    var legendary = SettingsRegistry.require("legendaryResistanceOverridesAutoFail");
    assertThat(legendary.defaultValue()).isEqualTo(true);
    assertThat(legendary.tier()).isEqualTo(SettingsRegistry.Tier.ASK_ON_FIRST_USE);
    assertThat(legendary.parse("false")).isEqualTo(false);
  }

  @Test
  void environmentSettingsHaveTheDefaultsAndTiersOfPartH() {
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
