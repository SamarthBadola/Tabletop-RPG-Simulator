package com.github.sbadolankaur.rpg.engine.fall;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class FallTest {
  private static final int DEFAULT = 500;

  private static long next;

  private static UUID id() {
    return new UUID(0, ++next);
  }

  private static Fall fall(int feet) {
    return Fall.pending(id(), id(), feet, "DM", null);
  }

  @Test
  void aFallNoLongerThanTheDescentLandsAtOnce() {
    assertThat(fall(30).begin(DEFAULT).state()).isEqualTo(FallState.LANDED);
    assertThat(fall(500).begin(DEFAULT).state()).isEqualTo(FallState.LANDED);
  }

  @Test
  void aFallOfFifteenHundredFeetDescendsFiveHundredAtEachTurnEnd() {
    var begun = fall(1500).begin(DEFAULT);
    assertThat(begun.state()).isEqualTo(FallState.DESCENDING);
    assertThat(begun.remainingFeet()).isEqualTo(1000);
    var next = begun.endOfTurn(DEFAULT);
    assertThat(next.remainingFeet()).isEqualTo(500);
    assertThat(next.state()).isEqualTo(FallState.DESCENDING);
    var last = next.endOfTurn(DEFAULT);
    assertThat(last.state()).isEqualTo(FallState.LANDED);
    assertThat(last.remainingFeet()).isZero();
    assertThat(last.distanceFeet()).isEqualTo(1500);
  }

  @Test
  void aSettingOfZeroMakesEveryFallInstant() {
    assertThat(fall(1500).begin(0).state()).isEqualTo(FallState.LANDED);
  }

  @Test
  void aChangeOfTheSettingWhileDescendingAppliesAtTheNextTurnEnd() {
    var begun = fall(1500).begin(DEFAULT);
    assertThat(begun.endOfTurn(250).remainingFeet()).isEqualTo(750);
    assertThat(begun.endOfTurn(0).state()).isEqualTo(FallState.LANDED);
  }

  @Test
  void aFinalFallChangesNothing() {
    var landed = fall(30).begin(DEFAULT);
    assertThat(landed.begin(DEFAULT)).isEqualTo(landed);
    assertThat(landed.endOfTurn(DEFAULT)).isEqualTo(landed);
    assertThat(landed.cancel()).isEqualTo(landed);
    assertThat(landed.overridden(0)).isEqualTo(landed);
    var cancelled = fall(1500).begin(DEFAULT).cancel();
    assertThat(cancelled.state()).isEqualTo(FallState.CANCELLED);
    assertThat(cancelled.endOfTurn(DEFAULT)).isEqualTo(cancelled);
    assertThat(cancelled.landed()).isFalse();
  }

  @Test
  void twoCreaturesFallingFromTheSamePitAreTwoFalls() {
    var first = fall(40).begin(DEFAULT);
    var second = fall(40).cancel();
    assertThat(first.state()).isEqualTo(FallState.LANDED);
    assertThat(second.state()).isEqualTo(FallState.CANCELLED);
    assertThat(first.id()).isNotEqualTo(second.id());
  }

  @Test
  void aFallThatHasNotBegunIsPendingAndCanBeCancelled() {
    var pending = fall(60);
    assertThat(pending.state()).isEqualTo(FallState.PENDING);
    assertThat(pending.endOfTurn(DEFAULT)).isEqualTo(pending);
    assertThat(pending.cancel().state()).isEqualTo(FallState.CANCELLED);
  }
}
