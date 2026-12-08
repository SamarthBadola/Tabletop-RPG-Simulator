package com.github.sbadolankaur.rpg.engine.dice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

class SecureRandomSourceTest {
  @Test
  void everyDrawFallsInsideItsBound() {
    var source = new SecureRandomSource();

    for (int bound : new int[] {2, 6, 20, 100}) {
      for (int attempt = 0; attempt < 200; attempt++) {
        assertThat(source.nextInt(bound)).isBetween(0, bound - 1);
      }
    }
  }

  @Test
  void aSingleSidedDieAlwaysDrawsZero() {
    assertThat(new SecureRandomSource().nextInt(1)).isZero();
  }

  @Test
  void aNonPositiveBoundIsRefused() {
    var source = new SecureRandomSource();

    assertThatThrownBy(() -> source.nextInt(0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("bound must be positive");
    assertThatThrownBy(() -> source.nextInt(-5)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void drawsAreTakenFromTheInjectedGenerator() {
    var fixed =
        new SecureRandom() {
          @Override
          public int nextInt(int bound) {
            return bound - 2;
          }
        };

    assertThat(new SecureRandomSource(fixed).nextInt(20)).isEqualTo(18);
  }

  @Test
  void aMissingGeneratorIsRefused() {
    assertThatThrownBy(() -> new SecureRandomSource(null)).isInstanceOf(NullPointerException.class);
  }
}
