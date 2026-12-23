package com.github.sbadolankaur.rpg.rest.web;

import static com.github.sbadolankaur.rpg.rest.application.RestInput.invalid;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.web.CommandForm;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Kind;
import com.github.sbadolankaur.rpg.rest.application.RestInput;
import com.github.sbadolankaur.rpg.rest.application.RestInput.PlayerPlan;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

final class RestForm {
  private static final Pattern CHOICE =
      Pattern.compile("([A-Za-z]+)\\[([^\\[\\]]+)\\](?:\\[([^\\[\\]]+)\\])?");
  private final MultiValueMap<String, String> fields;

  RestForm(MultiValueMap<String, String> fields) {
    this.fields = fields;
  }

  Envelope envelope() {
    return new CommandForm(
            parse("actionId", single("actionId", "actionId"), UUID::fromString),
            parse("expectedVersion", single("expectedVersion", "expectedVersion"), Long::valueOf))
        .envelope();
  }

  UUID id(String field) {
    String value = single(field, field);
    return value == null || value.isBlank() ? null : parse(field, value, UUID::fromString);
  }

  PlayerPlan playerPlan(UUID character) {
    var scoped = new LinkedMultiValueMap<String, String>();
    scoped.add("kind", "short");
    scoped.add("durationMinutes", "60");
    scoped.add("participantIds", character.toString());
    for (var entry : fields.entrySet()) {
      String name = entry.getKey();
      if (List.of("_csrf", "actionId", "expectedVersion", "characterId").contains(name)) continue;
      String field = name.split("\\[", 2)[0];
      if (!List.of(
              "spendCount",
              "spendUntil",
              "studyItemId",
              "recoverHitDice",
              "arcaneRecovery",
              "oneByOne")
          .contains(field)) throw invalid(name, "INCORRECT");
      boolean nested = field.equals("recoverHitDice") || field.equals("arcaneRecovery");
      if (!nested && name.equals(field)) {
        if (scoped.putIfAbsent(field + "[" + character + "]", entry.getValue()) != null)
          throw invalid(field, "INCORRECT");
        continue;
      }
      var match = CHOICE.matcher(name);
      if (!match.matches()
          || !character.equals(parse(field, match.group(2), UUID::fromString))
          || nested != (match.group(3) != null)) throw invalid(field, "INCORRECT");
      if (scoped.putIfAbsent(name, entry.getValue()) != null) throw invalid(field, "INCORRECT");
    }
    return new PlayerPlan(new RestForm(scoped).input(), character);
  }

  RestInput input() {
    var counts = new HashMap<UUID, Integer>();
    var targets = new HashMap<UUID, Integer>();
    var live = new HashMap<UUID, Boolean>();
    var food = new HashMap<UUID, Boolean>();
    var dice = new HashMap<UUID, Map<Integer, Integer>>();
    var slots = new HashMap<UUID, Map<Integer, Integer>>();
    var study = new HashMap<UUID, UUID>();
    for (String name : fields.keySet()) {
      var match = CHOICE.matcher(name);
      if (!match.matches()) {
        String field = name.split("\\[", 2)[0];
        if (List.of(
                "spendCount",
                "spendUntil",
                "oneByOne",
                "ateAndDrank",
                "recoverHitDice",
                "arcaneRecovery",
                "studyItemId")
            .contains(field)) throw invalid(field, "INCORRECT");
        continue;
      }
      String field = match.group(1);
      if (!List.of(
              "spendCount",
              "spendUntil",
              "oneByOne",
              "ateAndDrank",
              "recoverHitDice",
              "arcaneRecovery",
              "studyItemId")
          .contains(field)) continue;
      String value = single(name, field);
      if (value == null || value.isBlank()) continue;
      UUID id = parse(field, match.group(2), UUID::fromString);
      boolean nested = field.equals("recoverHitDice") || field.equals("arcaneRecovery");
      if (nested != (match.group(3) != null)) throw invalid(field, "INCORRECT");
      switch (field) {
        case "spendCount" -> put(counts, id, parse(field, value, Integer::valueOf), field);
        case "spendUntil" -> put(targets, id, parse(field, value, Integer::valueOf), field);
        case "oneByOne" -> {
          if (flag(name)) put(live, id, true, field);
        }
        case "ateAndDrank" -> put(food, id, yesNo(field, value), field);
        case "recoverHitDice" -> nested(dice, id, match.group(3), value, field);
        case "arcaneRecovery" -> nested(slots, id, match.group(3), value, field);
        case "studyItemId" -> put(study, id, parse(field, value, UUID::fromString), field);
        default -> throw new IllegalStateException("Unknown rest choice");
      }
    }
    String kind = single("kind", "kind");
    String duration = single("durationMinutes", "durationMinutes");
    if (kind == null) throw invalid("kind", "REQUIRED");
    if (duration == null) throw invalid("durationMinutes", "REQUIRED");
    return new RestInput(
        kind(kind),
        parse("durationMinutes", duration, Integer::valueOf),
        ids("participantIds"),
        counts,
        targets,
        flag("interrupted"),
        food,
        dice,
        slots,
        ids("songOfRestPerformerIds"),
        ids("songOfRestExcludedIds"),
        study,
        ids("diseaseSaveIds"),
        live);
  }

  static Kind kind(String value) {
    return parse("kind", value, raw -> Kind.valueOf(raw.toUpperCase(Locale.ROOT)));
  }

  private List<UUID> ids(String field) {
    return fields.getOrDefault(field, List.of()).stream()
        .map(raw -> parse(field, raw, UUID::fromString))
        .toList();
  }

  private static void nested(
      Map<UUID, Map<Integer, Integer>> output, UUID id, String key, String value, String field) {
    put(
        output.computeIfAbsent(id, ignored -> new HashMap<>()),
        parse(field, key, Integer::valueOf),
        parse(field, value, Integer::valueOf),
        field);
  }

  private static <K, V> void put(Map<K, V> map, K key, V value, String field) {
    if (map.putIfAbsent(key, value) != null) throw invalid(field, "INCORRECT");
  }

  private static boolean yesNo(String field, String value) {
    return switch (value) {
      case "yes" -> true;
      case "no" -> false;
      default -> throw invalid(field, "UNKNOWN_VALUE");
    };
  }

  boolean flag(String field) {
    String value = single(field, field);
    if (value == null) return false;
    return switch (value) {
      case "true", "on", "1" -> true;
      case "false", "off", "0" -> false;
      default -> throw invalid(field, "UNKNOWN_VALUE");
    };
  }

  String single(String key, String field) {
    var values = fields.getOrDefault(key, List.of());
    if (values.size() > 1) throw invalid(field, "INCORRECT");
    return values.isEmpty() ? null : values.getFirst();
  }

  static <T> T parse(String field, String value, Function<String, T> parser) {
    if (value == null) throw invalid(field, "REQUIRED");
    try {
      return parser.apply(value);
    } catch (IllegalArgumentException error) {
      throw invalid(field, "UNKNOWN_VALUE");
    }
  }
}
