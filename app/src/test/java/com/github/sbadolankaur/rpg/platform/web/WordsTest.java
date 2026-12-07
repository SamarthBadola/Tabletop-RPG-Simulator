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
  void aContentKeyReadsAsAName() {
    assertThat(words.key("srd-5.1:prone")).isEqualTo("Prone");
    assertThat(words.key("srd-5.1:fire_bolt")).isEqualTo("Fire bolt");
    assertThat(words.key("poisoned")).isEqualTo("Poisoned");
    assertThat(words.key(null)).isEmpty();
  }

  @Test
  void aUserAgentReadsAsABrowserOnASystem() {
    assertThat(
            words.device(
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) HeadlessChrome/158.0 Safari/537.36"))
        .isEqualTo("Chrome on Linux");
    assertThat(
            words.device(
                "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605 Version/17.0 Mobile Safari/604"))
        .isEqualTo("Safari on iOS");
    assertThat(
            words.device("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Gecko/20100101 Firefox/130.0"))
        .isEqualTo("Firefox on Windows");
    assertThat(words.device("curl/8.0")).isEqualTo("Unknown device");
    assertThat(words.device(null)).isEqualTo("Unknown device");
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
