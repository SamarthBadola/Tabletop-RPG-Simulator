package com.github.sbadolankaur.rpg.engine.fall;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The cases every FallDistanceProvider must give the same answer to (T-89, WE-H5, WE-H6). The
 * elevation adapter of version 2 extends this class and returns the same distances.
 */
abstract class FallDistanceProviderContractTest {
  private static final UUID CREATURE = UUID.fromString("00000000-0000-0000-0000-000000000002");

  /** A provider that reports the given distance for the creature. */
  abstract FallDistanceProvider providerFor(int feet);

  private int rounded(int feet) {
    return FallRules.roundedDistance(providerFor(feet), new FallRequest(CREATURE, feet));
  }

  @Test
  void thirtyFiveFeetIsThreeDice() {
    assertThat(FallRules.dice(rounded(35))).isEqualTo(3);
  }

  @Test
  void fiveFeetIsNoDamage() {
    assertThat(FallRules.landing(rounded(5), null, false, false).avoidsDamage()).isTrue();
  }

  @Test
  void theCallerRoundsOnceAndTheCapAppliesAtTwoHundredFeet() {
    assertThat(rounded(199)).isEqualTo(190);
    assertThat(FallRules.dice(rounded(1000))).isEqualTo(20);
  }
}
