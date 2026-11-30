package com.github.sbadolankaur.rpg.character.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.character.application.Characters.Step;
import org.junit.jupiter.api.Test;

class CreationMessagesTest {
  @Test
  void aRefusalSendsThePersonToTheStepThatOwnsTheField() {
    assertThat(CreationMessages.stepOf("fightingStyleKey", Step.EQUIPMENT)).isEqualTo(Step.CLASS);
    assertThat(CreationMessages.stepOf("abilityScores", Step.BACKGROUND)).isEqualTo(Step.ABILITIES);
    assertThat(CreationMessages.stepOf("languageChoices", Step.EQUIPMENT))
        .isEqualTo(Step.BACKGROUND);
    assertThat(CreationMessages.stepOf("equipmentChoices", Step.REVIEW)).isEqualTo(Step.EQUIPMENT);
    assertThat(CreationMessages.stepOf("cantripKeys", Step.REVIEW)).isEqualTo(Step.REVIEW);
    assertThat(CreationMessages.stepOf("name", Step.REVIEW)).isEqualTo(Step.REVIEW);
  }

  @Test
  void aRefusalWithoutAFieldStaysOnTheCurrentStep() {
    assertThat(CreationMessages.stepOf(null, Step.ABILITIES)).isEqualTo(Step.ABILITIES);
    assertThat(CreationMessages.stepOf("somethingNew", Step.CLASS)).isEqualTo(Step.CLASS);
  }

  @Test
  void aRefusalWithoutAFieldGetsAGeneralMessage() {
    assertThat(CreationMessages.of(null, null, null)).isEqualTo(CreationMessages.GENERIC);
    assertThat(CreationMessages.of(new FieldError("somethingNew", "INCORRECT"), null, null))
        .isEqualTo(CreationMessages.GENERIC);
  }

  @Test
  void messagesThatNeedNoWizardNameTheFix() {
    assertThat(CreationMessages.of(new FieldError("name", "REQUIRED"), null, null))
        .isEqualTo("Enter a name for your character.");
    assertThat(CreationMessages.of(new FieldError("fightingStyleKey", "REQUIRED"), null, null))
        .isEqualTo("Choose a fighting style for this class.");
    assertThat(CreationMessages.of(new FieldError("equipmentChoices", "INCORRECT"), null, null))
        .contains("does not belong to this class");
  }
}
