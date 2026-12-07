package com.github.sbadolankaur.rpg.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class WhenTest {
  private final When when = new When();

  @Test
  void aStoredMomentReadsAsADate() {
    assertThat(when.date(Instant.parse("2026-12-06T06:57:38.713483Z"))).isEqualTo("6 Dec 2026");
    assertThat(when.dateTime(Instant.parse("2026-12-06T06:57:38.713483Z")))
        .isEqualTo("6 Dec 2026, 06:57 UTC");
  }

  @Test
  void anOffsetIsMovedToUtcBeforeItIsShown() {
    OffsetDateTime late = OffsetDateTime.of(2026, 12, 6, 1, 30, 0, 0, ZoneOffset.ofHours(5));
    assertThat(when.dateTime(late)).isEqualTo("5 Dec 2026, 20:30 UTC");
    assertThat(when.date(late)).isEqualTo("5 Dec 2026");
  }

  @Test
  void aTextMomentIsParsedAndAnythingElseIsShownAsItIs() {
    assertThat(when.date("2026-01-02T03:04:05Z")).isEqualTo("2 Jan 2026");
    assertThat(when.date("2026-01-02T03:04:05+02:00")).isEqualTo("2 Jan 2026");
    assertThat(when.date("Never")).isEqualTo("Never");
    assertThat(when.date(null)).isEmpty();
  }
}
