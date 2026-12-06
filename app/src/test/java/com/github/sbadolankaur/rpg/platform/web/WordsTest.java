package com.github.sbadolankaur.rpg.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WordsTest {
  private final Words words = new Words();

  @Test
  void anEventTypeReadsAsASentence() {
    assertThat(words.sentence("CharacterCreated")).isEqualTo("Character created");
    assertThat(words.sentence("DamageTaken")).isEqualTo("Damage taken");
    assertThat(words.sentence("Rested")).isEqualTo("Rested");
    assertThat(words.sentence("Already a sentence")).isEqualTo("Already a sentence");
    assertThat(words.sentence(null)).isEmpty();
  }

  @Test
  void gameSecondsReadAsTheLargestUsefulUnits() {
    assertThat(words.gameTime(0)).isEqualTo("0 s");
    assertThat(words.gameTime(59)).isEqualTo("59 s");
    assertThat(words.gameTime(600)).isEqualTo("10 min");
    assertThat(words.gameTime(4200)).isEqualTo("1 h 10 min");
    assertThat(words.gameTime(3600)).isEqualTo("1 h");
    assertThat(words.gameTime(86400)).isEqualTo("1 day");
    assertThat(words.gameTime(90000)).isEqualTo("1 d 1 h");
    assertThat(words.gameTime(-5)).isEqualTo("0 s");
  }
}
