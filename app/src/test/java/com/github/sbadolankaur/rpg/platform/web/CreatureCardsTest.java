package com.github.sbadolankaur.rpg.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CreatureCardsTest {
  @Test
  void deadNeedsZeroHitPointsWhateverTheDeathSavesSay() {
    assertThat(CreatureCards.state(0, true, true)).isEqualTo("dead");
    assertThat(CreatureCards.state(5, true, false)).isNull();
    assertThat(CreatureCards.state(5, true, true)).isEqualTo("down");
  }

  @Test
  void aCreatureIsDownAtZeroHitPointsOrWhileUnconscious() {
    assertThat(CreatureCards.state(0, false, false)).isEqualTo("down");
    assertThat(CreatureCards.state(7, false, true)).isEqualTo("down");
    assertThat(CreatureCards.state(7, false, false)).isNull();
  }
}
