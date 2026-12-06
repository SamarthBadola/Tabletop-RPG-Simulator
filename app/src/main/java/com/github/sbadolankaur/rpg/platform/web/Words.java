package com.github.sbadolankaur.rpg.platform.web;

import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Plain words for values the templates would otherwise print as stored: an event type such as
 * {@code CharacterCreated} and a count of game seconds. Used as {@code @words.sentence(x)} and
 * {@code @words.gameTime(x)}.
 */
@Component("words")
public final class Words {
  /** {@code DamageTaken} becomes {@code Damage taken}. Text that has spaces already is kept. */
  public String sentence(String type) {
    if (type == null || type.isBlank()) {
      return "";
    }
    if (type.contains(" ")) {
      return type;
    }
    var out = new StringBuilder(type.length() + 4);
    for (int i = 0; i < type.length(); i++) {
      char c = type.charAt(i);
      if (i > 0 && Character.isUpperCase(c) && !Character.isUpperCase(type.charAt(i - 1))) {
        out.append(' ');
      }
      out.append(i == 0 ? c : Character.toLowerCase(c));
    }
    return out.substring(0, 1).toUpperCase(Locale.ROOT) + out.substring(1);
  }

  /** Game seconds as {@code 0 s}, {@code 10 min} or {@code 1 h 10 min}. */
  public String gameTime(Number seconds) {
    if (seconds == null) {
      return "";
    }
    long total = Math.max(0, seconds.longValue());
    if (total < 60) {
      return total + " s";
    }
    long minutes = total / 60;
    if (minutes < 60) {
      return minutes + " min";
    }
    long hours = minutes / 60;
    long rest = minutes % 60;
    if (hours < 24) {
      return rest == 0 ? hours + " h" : hours + " h " + rest + " min";
    }
    long days = hours / 24;
    long restHours = hours % 24;
    return restHours == 0 ? days + (days == 1 ? " day" : " days") : days + " d " + restHours + " h";
  }
}
