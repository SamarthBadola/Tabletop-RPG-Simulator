package com.github.sbadolankaur.rpg.engine.fall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class FallRulesTest {
  private static final UUID CREATURE = UUID.fromString("00000000-0000-0000-0000-000000000001");

  @Test
  void everyDistanceFromZeroToTwoHundredFiftyGivesTheRightDice() {
    for (int feet = 0; feet <= 250; feet++) {
      int rounded = FallRules.roundDown(feet);
      assertThat(rounded).isEqualTo(feet / 10 * 10);
      assertThat(FallRules.dice(rounded)).isEqualTo(Math.min(20, feet / 10));
    }
    assertThat(FallRules.roundDown(9)).isZero();
    assertThat(FallRules.dice(200)).isEqualTo(20);
    assertThat(FallRules.dice(250)).isEqualTo(20);
  }

  @Test
  void aNegativeDistanceIsRejected() {
    assertThatThrownBy(() -> FallRules.roundDown(-1)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aFallOfThirtyFiveFeetRollsThreeDiceAndLandsProne() {
    int rounded =
        FallRules.roundedDistance(new DmEnteredFallDistance(), new FallRequest(CREATURE, 35));
    var landing = FallRules.landing(rounded, null, false, false);
    assertThat(rounded).isEqualTo(30);
    assertThat(landing.damage()).isEqualTo("3d6");
    assertThat(landing.prone()).isTrue();
  }

  @Test
  void aFallOfFiveFeetIsNoFallAtAll() {
    int rounded =
        FallRules.roundedDistance(new DmEnteredFallDistance(), new FallRequest(CREATURE, 5));
    var landing = FallRules.landing(rounded, null, false, false);
    assertThat(rounded).isZero();
    assertThat(landing.damage()).isNull();
    assertThat(landing.prone()).isFalse();
  }

  @Test
  void eachOfTheFourWaysToAvoidDamageAvoidsProneToo() {
    var shortFall = FallRules.landing(0, null, false, false);
    var none = FallRules.landing(30, 0, false, false);
    var feather = FallRules.landing(30, null, true, false);
    var immune = FallRules.landing(30, null, false, true);
    for (var landing : new FallRules.Landing[] {shortFall, none, feather, immune}) {
      assertThat(landing.avoidsDamage()).isTrue();
      assertThat(landing.damage()).isNull();
      assertThat(landing.prone()).isFalse();
    }
  }

  @Test
  void resistanceDoesNotAvoidDamageOrProne() {
    // Resistance halves the damage later and is not an input of the landing at all.
    var landing = FallRules.landing(30, null, false, false);
    assertThat(landing.avoidsDamage()).isFalse();
    assertThat(landing.prone()).isTrue();
  }

  @Test
  void aDmOverrideChangesTheDiceAndIsCapped() {
    assertThat(FallRules.landing(30, 1, false, false).damage()).isEqualTo("1d6");
    assertThat(FallRules.landing(30, 25, false, false).damage()).isEqualTo("20d6");
    assertThat(FallRules.landing(0, 2, false, false).prone()).isFalse();
    assertThatThrownBy(() -> FallRules.landing(30, -1, false, false))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theDmOverrideOfNoneIsRecordedOnTheFall() {
    var fall = Fall.pending(UUID.randomUUID(), CREATURE, 30, "DM", null).overridden(0);
    assertThat(fall.overrideDice()).isZero();
    assertThat(fall.landing(false, false).avoidsDamage()).isTrue();
  }
}
