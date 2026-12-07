package com.github.sbadolankaur.rpg.platform.web;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Turns a stored moment into words a person can read, for the templates as {@code @when.date(x)}
 * and {@code @when.dateTime(x)}. Moments are shown in UTC, which the page says, because the server
 * does not know the reader's time zone. A value that is not a moment is shown as it is, so a page
 * never fails for want of a date.
 */
@Component("when")
public final class When {
  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm 'UTC'", Locale.ENGLISH);

  public String date(Object moment) {
    return format(moment, DATE);
  }

  public String dateTime(Object moment) {
    return format(moment, DATE_TIME);
  }

  private static String format(Object moment, DateTimeFormatter pattern) {
    if (moment == null) {
      return "";
    }
    ZonedDateTime utc = toUtc(moment);
    return utc == null ? moment.toString() : pattern.format(utc);
  }

  private static ZonedDateTime toUtc(Object moment) {
    if (moment instanceof Instant instant) {
      return instant.atZone(ZoneOffset.UTC);
    }
    if (moment instanceof OffsetDateTime offset) {
      return offset.atZoneSameInstant(ZoneOffset.UTC);
    }
    if (moment instanceof ZonedDateTime zoned) {
      return zoned.withZoneSameInstant(ZoneOffset.UTC);
    }
    if (moment instanceof TemporalAccessor) {
      return null;
    }
    String text = moment.toString().trim();
    try {
      return Instant.parse(text).atZone(ZoneOffset.UTC);
    } catch (RuntimeException notAnInstant) {
      try {
        return OffsetDateTime.parse(text).atZoneSameInstant(ZoneOffset.UTC);
      } catch (RuntimeException notAnOffset) {
        return null;
      }
    }
  }
}
