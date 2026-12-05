package com.github.sbadolankaur.rpg.content;

import com.github.sbadolankaur.rpg.engine.affliction.AfflictionTable;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.monster.StatBlockValidator;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

final class PackValidation {
  private PackValidation() {}

  static void text(
      PackLayout.Draft draft, Map<String, String> files, List<ContentFinding> findings) {
    PackLayout.walk(
        draft.body(),
        "",
        entry -> {
          JsonNode field = entry.node();
          if (field.isString() && forbidden(field.asString())) {
            add(
                findings,
                draft,
                entry.pointer(),
                "CS-SEC-006",
                "A string contains control or formatting characters");
          }
          if (field.isString() && inlineProse(entry.pointer())) {
            if (field.asString().getBytes(StandardCharsets.UTF_8).length
                > PackLimits.INLINE_TEXT_BYTES) {
              add(findings, draft, entry.pointer(), "CS-ENV-007", "Inline text exceeds 16 KiB");
            }
          }
          if (field.isObject()
              && field.has("file")
              && forbidden(files.getOrDefault(field.path("file").asString(""), ""))) {
            add(
                findings,
                draft,
                entry.pointer(),
                "CS-SEC-006",
                "Referenced prose contains control or formatting characters");
          }
        });
  }

  static void itemLight(PackLayout.Draft draft, List<ContentFinding> findings) {
    if (draft.kind() != ContentKind.ITEM || !draft.body().has("emits")) return;
    var light = draft.body().path("emits");
    int dim = light.path("dim_ft").asInt();
    if (light.path("bright_ft").asInt() > dim || light.path("hoodedDimFeet").asInt() > dim)
      add(
          findings,
          draft,
          "/emits",
          "CS-ENV-001",
          "The dim radius must cover the bright and hooded radii");
    if (!light.has("burnSeconds")
        && (!draft.body().path("activation").has("igniteDamage")
            || !"sphere".equals(light.path("shape").asString())))
      add(
          findings,
          draft,
          "/emits",
          "CS-ENV-001",
          "An emitter needs a fuel duration or a spherical weapon ignition");
  }

  static void lairOptions(PackLayout.Draft draft, List<ContentFinding> findings) {
    if (draft.kind() != ContentKind.MONSTER) return;
    PackLayout.walk(
        draft.body(),
        "",
        entry -> {
          if (entry.pointer().endsWith("/noRepeat") && !entry.pointer().startsWith("/lairOptions/"))
            add(
                findings,
                draft,
                entry.pointer(),
                "CS-ENV-001",
                "Only lair options may declare noRepeat");
        });
    var names = new HashSet<String>();
    var options = draft.body().path("lairOptions");
    for (int i = 0; i < options.size(); i++) {
      String name = options.get(i).path("name").asString();
      if (name.isBlank() || !names.add(name))
        add(
            findings,
            draft,
            "/lairOptions/" + i + "/name",
            "CS-ENV-001",
            "Each lair option needs a distinct name");
    }
  }

  static void hazardEffects(PackLayout.Draft draft, List<ContentFinding> findings) {
    if (draft.kind() != ContentKind.HAZARD) return;
    PackLayout.walk(
        draft.body().path("effects"),
        "/effects",
        entry -> {
          if ("save".equals(entry.node().path("type").asString()) && !entry.node().has("dc")) {
            add(
                findings,
                draft,
                entry.pointer() + "/dc",
                "CS-ENV-001",
                "A hazard save requires a DC");
          }
        });
  }

  static void afflictionTable(PackLayout.Draft draft, List<ContentFinding> findings) {
    if (draft.kind() != ContentKind.AFFLICTION_TABLE) return;
    try {
      var die = DiceExpression.parse(draft.body().path("die").asString());
      if (!"1d100".equals(die.canonical())) throw new IllegalArgumentException();
    } catch (IllegalArgumentException bad) {
      add(findings, draft, "/die", "CS-ENV-001", "An affliction table rolls one d100");
    }
    try {
      var rows = new ArrayList<AfflictionTable.Row>();
      for (var row : draft.body().path("rows")) {
        rows.add(
            new AfflictionTable.Row(
                row.path("from").asInt(),
                row.path("to").asInt(),
                row.path("affliction").asString()));
      }
      new AfflictionTable(100, rows);
    } catch (IllegalArgumentException bad) {
      add(findings, draft, "/rows", "CS-ENV-001", "Affliction rows must cover every face once");
    }
  }

  static void afflictionWeights(PackLayout.Draft draft, List<ContentFinding> findings) {
    if (draft.kind() != ContentKind.AFFLICTION || !draft.body().has("conditionChoice")) return;
    var choices = draft.body().path("conditionChoice");
    if (!choices.isArray()) return;
    long weight = 0;
    for (var choice : choices) weight += choice.path("weight").asInt();
    if (weight != 100)
      add(
          findings,
          draft,
          "/conditionChoice",
          "CS-ENV-001",
          "Condition weights must add up to 100");
  }

  static boolean inlineProse(String pointer) {
    return pointer.matches(
            ".*/(text|source|higherLevel|equipment|languages|lairActions|regionalEffects|reactionTrigger|dmToggle)$")
        || pointer.matches(".*/(notes|flags)/[0-9]+$");
  }

  private static boolean forbidden(String text) {
    return text.codePoints()
        .anyMatch(
            cp ->
                cp != '\n'
                    && cp != '\t'
                    && cp != '\r'
                    && (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT));
  }

  static void consistency(PackLayout.Draft draft, List<ContentFinding> findings) {
    JsonNode body = draft.body();
    switch (draft.kind()) {
      case SPELL, ITEM -> {
        int tier = body.path("tier").intValue();
        if ((body.path("effects").size() > 0) != (tier == 2)) {
          add(findings, draft, "/effects", "CS-VAL-006", "Exactly tier 2 has effects");
        }
        boolean hasRolls = body.path("rolls").size() > 0;
        if (draft.kind() == ContentKind.SPELL
            && ((tier == 1 && !hasRolls) || (tier == 0 && hasRolls))) {
          add(
              findings,
              draft,
              "/rolls",
              "CS-VAL-006",
              "Tier 1 needs rolls and tier 0 cannot have them");
        }
      }
      case CLASS -> {
        int at = 1;
        for (JsonNode level : body.path("levels")) {
          if (level.path("level").intValue() != at) {
            add(
                findings,
                draft,
                "/levels/" + (at - 1),
                "CS-ENV-002",
                "Class levels must start at 1 and have no gaps");
          }
          ++at;
        }
      }
      case MONSTER -> monster(draft, findings);
      default -> {}
    }
  }

  private static void monster(PackLayout.Draft draft, List<ContentFinding> findings) {
    @SuppressWarnings("unchecked")
    Map<String, Object> block = PackJson.MAPPER.convertValue(draft.body(), Map.class);
    for (var finding : StatBlockValidator.check(block)) {
      if (StatBlockValidator.SRD_PRINTED_DEVIATIONS.contains(
          draft.body().path("key").asString() + finding.pointer())) continue;
      add(findings, draft, finding.pointer(), "CS-VAL-004", finding.message());
    }
  }

  private static void add(
      List<ContentFinding> list,
      PackLayout.Draft draft,
      String pointer,
      String rule,
      String message) {
    list.add(new ContentFinding(draft.file(), pointer, rule, message));
  }
}
