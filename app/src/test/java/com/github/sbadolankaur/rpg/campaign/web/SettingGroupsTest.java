package com.github.sbadolankaur.rpg.campaign.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.SettingRow;
import com.github.sbadolankaur.rpg.campaign.application.SettingsRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;

class SettingGroupsTest {
  private static List<SettingRow> rows() {
    return SettingsRegistry.all().stream()
        .map(definition -> new SettingRow(definition, null, true, null, null, "default"))
        .toList();
  }

  @Test
  void everySettingHasAHeadingOfItsOwn() {
    var groups = SettingGroups.of(rows());
    assertThat(groups).extracting(SettingGroups.Group::id).doesNotContain("other");
    assertThat(groups.stream().mapToInt(group -> group.rows().size()).sum())
        .isEqualTo(SettingsRegistry.all().size());
  }

  @Test
  void theTableComesFirstAndHoldsTheSetupChoices() {
    var first = SettingGroups.of(rows()).getFirst();
    assertThat(first.id()).isEqualTo("table");
    assertThat(first.rows())
        .extracting(row -> row.definition().key())
        .containsExactlyElementsOf(SettingsRegistry.WIZARD_KEYS);
  }
}
