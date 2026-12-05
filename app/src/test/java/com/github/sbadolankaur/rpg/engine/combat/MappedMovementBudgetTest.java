package com.github.sbadolankaur.rpg.engine.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MappedMovementBudgetTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Test
  void trueDiagonalCostsAreExactAcrossMovesAndOtherActions() {
    var budget = TurnBudget.start().moveScaled(141, 15, 0).bonusAction();
    assertThat(budget.movementSpentScaled()).isEqualTo(141);
    assertThat(budget.movementRemainingScaled(15)).isEqualTo(159);
    assertThat(budget.movementRemaining(15)).isEqualTo(7);
    assertThatThrownBy(() -> budget.move(8, 15)).isInstanceOf(IllegalStateException.class);
    assertThat(budget.moveScaled(141, 15, 0).movementRemainingScaled(15)).isEqualTo(18);
    assertThat(budget.dash().movementRemainingScaled(15)).isEqualTo(459);
  }

  @Test
  void alternatingParitySurvivesTheEncounterSnapshotAndResetsAtTurnStart() {
    var budget = TurnBudget.start().moveScaled(100, 30, 1).interact(false);
    var restored = JSON.readValue(JSON.writeValueAsString(budget), TurnBudget.class);
    assertThat(restored.diagonalParity()).isOne();
    assertThat(restored.movementRemainingScaled(30)).isEqualTo(500);
    assertThat(TurnBudget.start().diagonalParity()).isZero();
  }

  @Test
  void olderSnapshotsKeepTheirWholeFeetAndStartWithNoDiagonalParity() {
    var legacy =
        """
        {"actions":1,"attacksLeft":0,"bonusAvailable":true,"interactionAvailable":true,
         "movementSpent":7,"dashes":0,"disengaged":false,"mainHandLightAttack":false,
         "actionSurged":false,"sneakAttackUsed":[],"hasteActionSpent":false}
        """;
    var budget = JSON.readValue(legacy, TurnBudget.class);
    assertThat(budget.movementSpentScaled()).isEqualTo(140);
    assertThat(budget.diagonalParity()).isZero();
  }
}
