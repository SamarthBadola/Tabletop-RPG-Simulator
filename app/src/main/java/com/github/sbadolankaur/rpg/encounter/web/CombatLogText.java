package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore.Event;
import com.github.sbadolankaur.rpg.platform.web.Words;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Says what happened in a combat log entry in a sentence, with the names of the creatures instead
 * of their ids, so the DM reads the outcome of a command where they gave it. Used by the encounter
 * page as {@code @combatLog.line(event, names)} and {@code @combatLog.latest(events, names)}. An
 * entry it has no sentence for is named by its type, and the raw details stay one click away.
 */
@Component("combatLog")
public final class CombatLogText {
  private static final int LATEST_LIMIT = 4;
  private static final java.util.Set<String> NOTABLE_STATES =
      java.util.Set.of("dying", "unconscious", "dead", "stable");
  private final Words words = new Words();

  /** One entry as a sentence, or null for an entry that adds nothing to read, such as a die. */
  public String line(Event event, Map<UUID, String> names) {
    JsonNode data = event.payload();
    return switch (event.type()) {
      case "InitiativeRolled" -> null;
      case "DiceRolled" -> roll(data.path("roll").path("terms"));
      case "DeathSaveResolved" -> {
        JsonNode health = data.path("health");
        yield name(names, data.path("combatantId"))
            + " rolled a death save: "
            + count(health.path("successes").asInt(), "success", "successes")
            + ", "
            + count(health.path("failures").asInt(), "failure", "failures")
            + ".";
      }
      case "AttackResolved" -> {
        String how =
            data.path("critical").asBoolean()
                ? "a critical hit"
                : data.path("hit").asBoolean() ? "a hit" : "a miss";
        yield name(names, data.path("actorId"))
            + " attacked "
            + name(names, data.path("targetId"))
            + weapon(data.path("weapon").asString(""))
            + ": "
            + how
            + ".";
      }
      case "DamageTaken" -> {
        String state = data.path("state").asString("").toLowerCase(Locale.ROOT);
        yield name(names, data.path("targetId"))
            + " took "
            + damage(data.path("damage"))
            + ", losing "
            + data.path("hitPointsLost").asInt()
            + " hit points"
            + (NOTABLE_STATES.contains(state) ? " and is now " + state + "." : ".");
      }
      case "HitPointsRegained" ->
          name(names, data.path("targetId"))
              + " regained "
              + data.path("amount").asInt()
              + " hit points.";
      case "RegenerationRegained" ->
          name(names, data.path("combatantId"))
              + " regenerated "
              + data.path("amount").asInt()
              + " hit points.";
      case "StableRecovered" -> name(names, data.path("combatantId")) + " regained 1 hit point.";
      case "SpellAttackCover" ->
          data.path("hit").isBoolean()
              ? name(names, data.path("casterId"))
                  + " cast at "
                  + name(names, data.path("targetId"))
                  + (data.path("hit").asBoolean() ? ": a hit." : ": a miss.")
              : words.sentence(event.type());
      case "TurnStarted" -> name(names, data.path("combatantId")) + "'s turn begins.";
      case "TurnEnded" -> name(names, data.path("combatantId")) + "'s turn ends.";
      default -> words.sentence(event.type());
    };
  }

  /**
   * What the last command did, oldest first: the entries after the latest turn boundary that have a
   * sentence. The list is newest first, as the log is.
   */
  public List<String> latest(List<Event> newestFirst, Map<UUID, String> names) {
    List<String> described = new ArrayList<>();
    List<String> fallback = new ArrayList<>();
    for (Event event : newestFirst) {
      if (event.type().equals("TurnStarted") || event.type().equals("TurnEnded")) break;
      if (event.type().equals("DiceRolled")) continue;
      String line = line(event, names);
      if (line == null) continue;
      // An entry with no sentence of its own, such as "Cover applied", only says that something
      // changed. It must not push the sentence that says who was hit out of the four lines.
      (line.equals(words.sentence(event.type())) ? fallback : described).add(line);
    }
    List<String> out =
        new ArrayList<>(
            (described.isEmpty() ? fallback : described)
                .subList(
                    0,
                    Math.min(LATEST_LIMIT, (described.isEmpty() ? fallback : described).size())));
    Collections.reverse(out);
    return out;
  }

  /**
   * Presentation metadata for a log entry already filtered to the viewer's audience. Corrections
   * and their undo events deliberately have no effect metadata.
   */
  public Effect effect(Event event) {
    var data = event.payload();
    String target = data.path("targetId").asString(data.path("combatantId").asString(""));
    if (target.isEmpty()) return null;
    return switch (event.type()) {
      case "AttackResolved", "SpellAttackCover" ->
          data.path("hit").isBoolean() && !data.path("hit").asBoolean()
              ? new Effect("miss", null, target, false)
              : null;
      case "DamageTaken" -> {
        int amount =
            data.path("damage").properties().stream()
                .mapToInt(entry -> entry.getValue().asInt())
                .sum();
        yield amount > 0
            ? new Effect("damage", amount, target, data.path("critical").asBoolean())
            : null;
      }
      case "HitPointsRegained", "RegenerationRegained" -> {
        int amount = data.path("amount").asInt();
        yield amount > 0 ? new Effect("heal", amount, target, false) : null;
      }
      case "StableRecovered" -> new Effect("heal", 1, target, false);
      default -> null;
    };
  }

  public record Effect(String kind, Integer amount, String target, boolean critical) {}

  private static String name(Map<UUID, String> names, JsonNode id) {
    try {
      String found = names.get(UUID.fromString(id.asString("")));
      return found == null ? "Someone" : found;
    } catch (IllegalArgumentException notAnId) {
      return "Someone";
    }
  }

  private static String roll(JsonNode terms) {
    if (!terms.isArray() || terms.isEmpty()) return null;
    int total = 0;
    Integer die = null;
    for (JsonNode term : terms) {
      total += term.path("sign").asInt(1) * term.path("subtotal").asInt();
      JsonNode dice = term.path("dice");
      if (die == null && dice.isArray() && !dice.isEmpty()) die = dice.get(0).path("value").asInt();
    }
    return "Rolled "
        + total
        + (die == null || die == total ? "" : " (the die showed " + die + ")")
        + ".";
  }

  private static String count(int number, String one, String many) {
    return number + " " + (number == 1 ? one : many);
  }

  private static String weapon(String key) {
    if (key.isBlank()) return "";
    String local = key.substring(key.indexOf(':') + 1).replaceAll("-\\d+$", "").replace('-', ' ');
    return " with " + local;
  }

  private static String damage(JsonNode amounts) {
    List<String> parts = new ArrayList<>();
    amounts
        .properties()
        .forEach(entry -> parts.add(entry.getValue().asInt() + " " + entry.getKey() + " damage"));
    return parts.isEmpty() ? "damage" : String.join(" and ", parts);
  }
}
