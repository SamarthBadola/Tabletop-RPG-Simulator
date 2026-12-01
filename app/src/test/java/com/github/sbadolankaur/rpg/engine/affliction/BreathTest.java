package com.github.sbadolankaur.rpg.engine.affliction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.affliction.Breath.State;
import org.junit.jupiter.api.Test;

/** T-95 with WE-H9 and RS-ENV-R27: holding, choking, the minimums and the suffocating marker. */
class BreathTest {
  private static final long TEN_AM = 10 * 3600L;

  @Test
  void aCreatureHoldsItsBreathForOneMinutePlusItsModifierInMinutesWithAMinimumOfThirtySeconds() {
    assertThat(Breath.holdSeconds(2)).isEqualTo(180L);
    assertThat(Breath.holdSeconds(0)).isEqualTo(60L);
    assertThat(Breath.holdSeconds(5)).isEqualTo(360L);
    assertThat(Breath.holdSeconds(-1)).isEqualTo(30L);
    assertThat(Breath.holdSeconds(-3)).isEqualTo(30L);
  }

  @Test
  void aChokingCreatureSurvivesItsModifierInRoundsWithAMinimumOfOne() {
    assertThat(Breath.chokingRounds(2)).isEqualTo(2);
    assertThat(Breath.chokingRounds(0)).isEqualTo(1);
    assertThat(Breath.chokingRounds(-1)).isEqualTo(1);
    assertThat(Breath.chokingRounds(5)).isEqualTo(5);
  }

  @Test
  void theClockMovesHoldingToChokingWhenTheBreathRunsOut() {
    var holding = Breath.NORMAL.startHolding(TEN_AM);

    assertThat(holding.state()).isEqualTo(State.HOLDING);
    assertThat(holding.heldSince()).isEqualTo(TEN_AM);
    assertThat(holding.advanceClock(TEN_AM + 179, 2)).isEqualTo(holding);
    var choking = holding.advanceClock(TEN_AM + 180, 2);
    assertThat(choking.state()).isEqualTo(State.CHOKING);
    assertThat(choking.roundsLeft()).isEqualTo(2);
    assertThat(choking.heldSince()).isNull();
  }

  @Test
  void aJumpOfTheClockPastTheBreathAlsoGivesChoking() {
    var choking = Breath.NORMAL.startHolding(0).advanceClock(3600, 2);

    assertThat(choking.state()).isEqualTo(State.CHOKING);
    assertThat(choking.roundsLeft()).isEqualTo(2);
  }

  @Test
  void constitutionFourteenPushedIntoDeepWaterDropsAtTheStartOfTheThirdTurnAfterChoking() {
    var choking = Breath.NORMAL.startHolding(TEN_AM).advanceClock(TEN_AM + 180, 2);

    var first = choking.startOfTurn();
    var second = first.breath().startOfTurn();
    var third = second.breath().startOfTurn();

    assertThat(first.droppedToZero()).isFalse();
    assertThat(first.breath().roundsLeft()).isEqualTo(1);
    assertThat(second.droppedToZero()).isFalse();
    assertThat(second.breath().roundsLeft()).isEqualTo(0);
    assertThat(third.droppedToZero()).isTrue();
    assertThat(third.breath().suffocating()).isTrue();
  }

  @Test
  void constitutionEightHoldsThirtySecondsThenOneRoundOfChoking() {
    var holding = Breath.NORMAL.startHolding(0);

    assertThat(holding.advanceClock(29, -1)).isEqualTo(holding);
    var choking = holding.advanceClock(30, -1);
    assertThat(choking.roundsLeft()).isEqualTo(1);
    var first = choking.startOfTurn();
    assertThat(first.droppedToZero()).isFalse();
    assertThat(first.breath().startOfTurn().droppedToZero()).isTrue();
  }

  @Test
  void theSuffocatingMarkerBlocksHealingAndStabilizingButNotDeathSaves() {
    var dropped = Breath.NORMAL.startChoking(1).startOfTurn().breath().startOfTurn().breath();

    assertThat(dropped.suffocating()).isTrue();
    assertThat(dropped.canBeHealed()).isFalse();
    assertThat(dropped.canBeStabilized()).isFalse();
    assertThat(dropped.makesDeathSaves()).isTrue();
    assertThat(Breath.NORMAL.canBeHealed()).isTrue();
    assertThat(Breath.NORMAL.canBeStabilized()).isTrue();
  }

  @Test
  void aCreatureThatAlreadyDroppedDoesNotDropAgainOnLaterTurns() {
    var dropped = Breath.NORMAL.startChoking(1).startOfTurn().breath().startOfTurn().breath();

    var later = dropped.startOfTurn();

    assertThat(later.droppedToZero()).isFalse();
    assertThat(later.breath()).isEqualTo(dropped);
  }

  @Test
  void theDmClearingTheStateEndsEverythingWhateverTheStage() {
    var dropped = Breath.NORMAL.startChoking(1).startOfTurn().breath().startOfTurn().breath();

    assertThat(dropped.breathes()).isEqualTo(Breath.NORMAL);
    assertThat(dropped.breathes().canBeHealed()).isTrue();
    assertThat(Breath.NORMAL.startHolding(5).breathes()).isEqualTo(Breath.NORMAL);
    assertThat(Breath.NORMAL.startChoking(2).breathes()).isEqualTo(Breath.NORMAL);
  }

  @Test
  void aNormalCreatureHasNoTurnEffectAndHoldingTwiceChangesNothing() {
    assertThat(Breath.NORMAL.startOfTurn().droppedToZero()).isFalse();
    assertThat(Breath.NORMAL.startOfTurn().breath()).isEqualTo(Breath.NORMAL);
    var holding = Breath.NORMAL.startHolding(100);
    assertThat(holding.startHolding(500)).isEqualTo(holding);
    assertThat(holding.startOfTurn().breath()).isEqualTo(holding);
  }

  @Test
  void aCreatureCanChokeAtOnceWithoutHoldingItsBreath() {
    var choking = Breath.NORMAL.startChoking(3);

    assertThat(choking.state()).isEqualTo(State.CHOKING);
    assertThat(choking.roundsLeft()).isEqualTo(3);
    assertThat(choking.startChoking(0)).isEqualTo(choking);
  }

  @Test
  void impossibleBreathStatesAreRejected() {
    assertThatThrownBy(() -> new Breath(State.HOLDING, null, null, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Breath(State.CHOKING, null, null, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Breath(State.NORMAL, null, null, true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Breath(State.CHOKING, null, -1, false))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
