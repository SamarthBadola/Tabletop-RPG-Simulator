package com.github.sbadolankaur.rpg.content;

import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.engine.kernel.ModOp;
import com.github.sbadolankaur.rpg.engine.kernel.Modifier;
import com.github.sbadolankaur.rpg.engine.kernel.Ratio;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

final class ContentVocabulary {
  static final int VERSION = 3;
  private static final List<String> ABILITIES = names("str dex con int wis cha");
  private static final List<String> SKILLS =
      names(
          "acrobatics animal_handling arcana athletics deception history insight intimidation "
              + "investigation medicine nature perception performance persuasion religion sleight_of_hand stealth survival");
  private static final Map<String, List<String>> ENUMS =
      Map.ofEntries(
          Map.entry("ability", ABILITIES),
          Map.entry("skill", SKILLS),
          Map.entry(
              "hazardCheck",
              java.util.stream.Stream.concat(ABILITIES.stream(), SKILLS.stream()).toList()),
          Map.entry("duration", Arrays.stream(DurationKind.values()).map(Enum::name).toList()),
          Map.entry("operation", Arrays.stream(ModOp.values()).map(Enum::name).toList()),
          Map.entry(
              "damageType",
              names(
                  "acid bludgeoning cold fire force lightning necrotic piercing poison psychic radiant slashing thunder")),
          Map.entry("size", names("tiny small medium large huge gargantuan")),
          Map.entry(
              "school",
              names(
                  "abjuration conjuration divination enchantment evocation illusion necromancy transmutation")),
          Map.entry(
              "creatureType",
              names(
                  "aberration beast celestial construct dragon elemental fey fiend giant humanoid monstrosity ooze plant undead")),
          Map.entry(
              "alignment",
              names(
                  "lawful_good neutral_good chaotic_good lawful_neutral neutral chaotic_neutral lawful_evil neutral_evil chaotic_evil unaligned any")),
          Map.entry(
              "recharge",
              names("SHORT_REST LONG_REST DAWN ROLL_INITIATIVE START_OF_OWN_TURN MANUAL")),
          Map.entry("hazardTrigger", names("STEP_ON ENTER_AREA START_TURN_IN_AREA ACTION DM")),
          Map.entry(
              "trigger",
              names(
                  "ON_MOVE_STEP BEFORE_ATTACK_ROLL AFTER_ATTACK_ROLL AFTER_HIT AFTER_DAMAGE_ROLL AFTER_SAVE_ROLL AFTER_SAVE_FAIL AFTER_CHECK_ROLL ON_CAST AFTER_DAMAGE_TAKEN ON_READIED_TRIGGER ON_TURN_END ON_DAWN START_OF_OWN_TURN")),
          Map.entry(
              "itemCategory",
              names("weapon armor shield gear tool consumable magic container ammunition")),
          Map.entry("rarity", names("common uncommon rare very_rare legendary artifact")),
          Map.entry(
              "weaponProperty",
              names(
                  "ammunition finesse heavy light loading range reach special thrown two_handed versatile")),
          Map.entry("equipmentPick", names("martial_weapon simple_weapon armor gear")),
          Map.entry("rollKind", names("attack save check damage initiative death_save")));

  private static final Map<String, Entry> CORE_EFFECTS =
      Map.of(
          "modifier",
          new Entry(
              """
        {"type":"object","additionalProperties":false,
        "required":["type","stat","operation","value"],
        "properties":{"type":{"const":"modifier"},"stat":{"type":"string"},"operation":{"$ref":"#/$defs/operation"},
        "value":{"anyOf":[{"type":"integer","minimum":-1000,"maximum":1000},{"type":"string","pattern":"^-?[0-9]{1,4}/[0-9]{1,4}$"}]},
        "appliesWhen":{"enum":["carried","equipped","attuned"]},
        "activeWhen":{"$ref":"common.schema.json#/$defs/predicate"},
        "duration":{"$ref":"common.schema.json#/$defs/duration"}}}
        """,
              ContentVocabulary::modifier),
          "heal",
          new Entry(
              """
              {"type":"object","additionalProperties":false,"required":["type","amount"],
               "properties":{"type":{"const":"heal"},"amount":{"$ref":"common.schema.json#/$defs/roll"}}}
              """,
              node -> new FeatureAmount(node.path("amount").asString())),
          "grant_action",
          new Entry(
              """
              {"type":"object","additionalProperties":false,"required":["type","amount"],
               "properties":{"type":{"const":"grant_action"},"amount":{"type":"integer","minimum":1},
               "only":{"type":"array","uniqueItems":true,"minItems":1,
                "items":{"enum":["attack_one_weapon","dash","disengage","hide","use_object"]}}}}
              """,
              node -> new FeatureAmount(node.path("amount").asString())),
          "damage_die_reroll",
          new Entry(
              """
              {"type":"object","additionalProperties":false,"required":["type","atOrBelow"],
               "properties":{"type":{"const":"damage_die_reroll"},"atOrBelow":{"type":"integer","minimum":1,"maximum":100}}}
              """,
              node -> new FeatureAmount(node.path("atOrBelow").asString())),
          "reaction_option",
          new Entry(
              """
              {"type":"object","additionalProperties":false,"required":["type","point"],
               "properties":{"type":{"const":"reaction_option"},"point":{"$ref":"#/$defs/trigger"}}}
              """,
              node -> new FeatureAmount(node.path("point").asString())),
          "grant_advantage",
          new Entry(
              """
              {"type":"object","additionalProperties":false,"required":["type","roll","activeWhen"],
               "properties":{"type":{"const":"grant_advantage"},"roll":{"$ref":"#/$defs/rollKind"},
               "activeWhen":{"$ref":"common.schema.json#/$defs/predicate"}}}
              """,
              node ->
                  new FeatureAdvantage(
                      node.path("roll").asString(), node.path("activeWhen").asString())),
          "two_weapon_fighting",
          new Entry(
              """
              {"type":"object","additionalProperties":false,"required":["type"],
               "properties":{"type":{"const":"two_weapon_fighting"}}}
              """,
              node -> Boolean.TRUE));
  private static final Map<String, Entry> EFFECTS = effects();

  private static Map<String, Entry> effects() {
    var entries = new TreeMap<>(CORE_EFFECTS);
    entries.put(
        "damage",
        new Entry(
            """
        {"type":"object","additionalProperties":false,"required":["type","amount","damageType"],
        "properties":{"type":{"const":"damage"},"amount":{"$ref":"common.schema.json#/$defs/roll"},
        "damageType":{"$ref":"#/$defs/damageType"},"halfOnSave":{"type":"boolean"}}}
        """,
            node -> new FeatureAmount(node.path("amount").asString())));
    entries.put(
        "hp_pool",
        new Entry(
            """
        {"type":"object","additionalProperties":false,"required":["type","amount","condition"],
        "properties":{"type":{"const":"hp_pool"},"amount":{"$ref":"common.schema.json#/$defs/roll"},
        "condition":{"type":"string","minLength":1,"maxLength":120}}}
        """,
            node -> new FeatureAmount(node.path("amount").asString())));
    entries.put(
        "condition",
        new Entry(
            """
        {"type":"object","additionalProperties":false,"required":["type","condition"],
        "properties":{"type":{"const":"condition"},"condition":{"type":"string","minLength":1,"maxLength":120},
        "repeatSave":{"enum":["end_turn","end_turn_or_damage"]},
        "endsOn":{"enum":["attack_or_cast","attack_roll","damage"]},
        "creature":{"enum":["target","caster"]},
        "levels":{"type":"integer","minimum":-6,"maximum":6},
        "duration":{"$ref":"common.schema.json#/$defs/duration"},
        "inForm":{"type":"string","minLength":1,"maxLength":40},
        "escape":{"type":"object","additionalProperties":false,"required":["ability","dc"],
          "properties":{"ability":{"enum":["strength","dexterity"]},"dc":{"type":"integer","minimum":1,"maximum":40},
            "disadvantage":{"type":"boolean"},
            "object":{"type":"object","additionalProperties":false,"required":["name","armorClass","hitPoints"],
              "properties":{"name":{"type":"string","minLength":1,"maxLength":60},
                "armorClass":{"type":"integer","minimum":1,"maximum":30},
                "hitPoints":{"type":"integer","minimum":1,"maximum":1000},
                "vulnerable":{"type":"array","items":{"type":"string"},"maxItems":12},
                "immune":{"type":"array","items":{"type":"string"},"maxItems":12}}}}}}}
        """,
            node -> new FeatureAmount(node.path("condition").asString())));
    entries.put(
        "forced_movement",
        new Entry(
            """
        {"type":"object","additionalProperties":false,"required":["type","distanceFeet"],
        "properties":{"type":{"const":"forced_movement"},"distanceFeet":{"type":"integer","minimum":1,"maximum":1000}}}
        """,
            node -> new FeatureAmount(node.path("distanceFeet").asString())));
    entries.put(
        "zone",
        new Entry(
            """
            {"type":"object","additionalProperties":false,"required":["type"],
             "oneOf":[{"required":["emits"]},{"required":["flags"]}],
             "properties":{"type":{"const":"zone"},
              "emits":{"type":"object","additionalProperties":false,
               "required":["bright_ft","dim_ft","shape","sunlight"],
               "properties":{"bright_ft":{"type":"integer","minimum":1,"maximum":1000},
                "dim_ft":{"type":"integer","minimum":1,"maximum":1000},
                "shape":{"const":"sphere"},"sunlight":{"type":"boolean"}}},
              "flags":{"type":"array","minItems":1,"maxItems":1,"items":{"const":"MAGICAL_DARKNESS"}},
              "dispelsOppositeThroughLevel":{"type":"integer","minimum":0,"maximum":9},
              "replacesPrevious":{"type":"boolean"}}}
            """,
            node -> Boolean.TRUE));
    for (String name : List.of("remove_condition", "dispel", "revive", "teleport", "identify")) {
      entries.put(
          name,
          new Entry(
              """
          {"type":"object","additionalProperties":false,"required":["type"],
          "properties":{"type":{"const":"%s"}%s}}
          """
                  .formatted(
                      name,
                      switch (name) {
                        case "remove_condition", "dispel" ->
                            """
                        ,"choice":{"type":"object","additionalProperties":false,"required":["kind"],
                         "properties":{"kind":{"enum":["condition","effect","condition_or_effect"]},
                         "conditionKeys":{"type":"array","minItems":1,"uniqueItems":true,
                          "items":{"$ref":"common.schema.json#/$defs/key"}},
                         "afflictionKinds":{"type":"array","minItems":1,"uniqueItems":true,
                          "items":{"enum":["DISEASE","POISON","MADNESS_SHORT","MADNESS_LONG","MADNESS_INDEFINITE"]}}}},
                         "checkAbility":{"enum":["spellcasting","str","dex","con","int","wis","cha"]}
                        """;
                        default -> "";
                      }),
              node -> Boolean.TRUE));
    }
    entries.put(
        "next_hit_rider",
        new Entry(
            """
        {"type":"object","additionalProperties":false,"required":["type","amount","damageType"],
        "properties":{"type":{"const":"next_hit_rider"},"amount":{"$ref":"common.schema.json#/$defs/roll"},
        "damageType":{"$ref":"#/$defs/damageType"},"once":{"type":"boolean"}}}
        """,
            node -> new FeatureAmount(node.path("amount").asString())));
    monsterEffects(entries);
    entries.put(
        "spell_attack",
        new Entry(
            """
        {"type":"object","additionalProperties":false,"required":["type"],
        "properties":{"type":{"const":"spell_attack"}}}
        """,
            node -> Boolean.TRUE));
    for (String name :
        List.of(
            "add_damage_dice",
            "reduce_damage",
            "roll_bonus_die",
            "roll_penalty_die",
            "proficiency_fraction",
            "condition_immunity",
            "turned",
            "off_hand_ability_damage",
            "rest_option",
            "evocation_savant",
            "sculpt_spells",
            "spend_resource")) {
      entries.put(
          name,
          new Entry(
              """
          {"type":"object","additionalProperties":false,"required":["type"],
           "properties":{"type":{"const":"%s"}}}
          """
                  .formatted(name),
              node -> Boolean.TRUE));
    }
    entries.put(
        "save",
        new Entry(
            """
            {"type":"object","additionalProperties":false,
             "oneOf":[{"required":["type","ability"],"not":{"anyOf":[
               {"required":["dc"]},{"required":["onSuccess"]},{"required":["effects"]}]}},
               {"required":["type","ability","dc","onSuccess","effects"]}],
             "properties":{"type":{"const":"save"},"ability":{"$ref":"#/$defs/ability"},
              "dc":{"type":"integer","minimum":1,"maximum":40},
              "onSuccess":{"enum":["none","half"]},
              "effects":{"type":"array","minItems":1,"items":{"type":"object"}}}}
            """,
            node ->
                new SaveEffect(
                    node.path("ability").asString(),
                    node.path("dc").asInt(),
                    node.path("onSuccess").asString())));
    entries.put(
        "start_fall",
        new Entry(
            """
            {"type":"object","additionalProperties":false,"required":["type","distanceFeet"],
             "properties":{"type":{"const":"start_fall"},
              "distanceFeet":{"type":"integer","minimum":0}}}
            """,
            node -> new StartFallEffect(node.path("distanceFeet").asInt())));
    for (String name : List.of("ends_affliction", "suppress_affliction")) {
      entries.put(
          name,
          new Entry(
              """
          {"type":"object","additionalProperties":false,"required":["type","kinds"],
           "properties":{"type":{"const":"%s"},
             "kinds":{"type":"array","minItems":1,"uniqueItems":true,"items":{
               "enum":["MADNESS_SHORT","MADNESS_LONG","MADNESS_INDEFINITE","DISEASE","POISON"]}},
             "dmJudged":{"type":"boolean"}}}
          """
                  .formatted(name),
              node -> Boolean.TRUE));
    }
    return Map.copyOf(entries);
  }

  /** The monster mechanics of Ruleset Specification 12.4 to 12.8 (vocabulary 3). */
  private static void monsterEffects(Map<String, Entry> entries) {
    monster(
        entries,
        "stay_up",
        "\"ability\",\"dcBase\"",
        """
        "ability":{"$ref":"#/$defs/ability"},"dcBase":{"type":"integer","minimum":0,"maximum":30},
        "exceptDamageTypes":{"type":"array","uniqueItems":true,"items":{"$ref":"#/$defs/damageType"}},
        "exceptCritical":{"type":"boolean"},"hitPoints":{"type":"integer","minimum":1,"maximum":10}
        """);
    monster(
        entries,
        "regeneration",
        "\"amount\"",
        """
        "amount":{"type":"string","pattern":"^[0-9]{1,3}$"},
        "suppressedBy":{"type":"array","uniqueItems":true,"items":{"$ref":"#/$defs/damageType"}},
        "delaysDeath":{"type":"boolean"}
        """);
    monster(
        entries,
        "zero_hp_rider",
        "\"damageType\"",
        """
        "damageType":{"$ref":"#/$defs/damageType"},"stable":{"type":"boolean"},
        "conditions":{"type":"array","uniqueItems":true,"items":{"type":"string","minLength":1,"maxLength":120}},
        "durationSeconds":{"type":"integer","minimum":1,"maximum":864000}
        """);
    monster(
        entries,
        "spellcasting",
        "\"ability\",\"level\",\"slots\",\"spells\"",
        """
        "ability":{"$ref":"#/$defs/ability"},"level":{"type":"integer","minimum":1,"maximum":20},
        "saveDc":{"type":"integer","minimum":1,"maximum":30},"attackBonus":{"type":"integer","minimum":-5,"maximum":30},
        "slots":{"type":"object","additionalProperties":false,
         "patternProperties":{"^[1-9]$":{"type":"integer","minimum":1,"maximum":9}}},
        "spells":{"type":"array","uniqueItems":true,"minItems":1,"items":{"$ref":"common.schema.json#/$defs/key"}}
        """);
    monster(entries, "legendary_resistance", "", "");
    monster(entries, "grapple_advantage", "", "");
    monster(entries, "advantage_near_ally", "\"roll\"", "\"roll\":{\"$ref\":\"#/$defs/rollKind\"}");
    monster(
        entries,
        "extra_damage_near_ally",
        "\"amount\"",
        """
        "amount":{"$ref":"common.schema.json#/$defs/roll"},"oncePerTurn":{"type":"boolean"}
        """);
    monster(
        entries,
        "surprise_attack_damage",
        "\"amount\"",
        "\"amount\":{\"$ref\":\"common.schema.json#/$defs/roll\"}");
    monster(entries, "sunlight_sensitivity", "", "");
    monster(
        entries,
        "keen_senses",
        "\"senses\"",
        """
        "senses":{"type":"array","minItems":1,"uniqueItems":true,"items":{"enum":["hearing","sight","smell"]}}
        """);
    monster(entries, "swarm", "", "");
    monster(entries, "reduce_hp_max", "", "");
    monster(entries, "rust_metal", "", "");
    monster(entries, "corrode_item", "", "");
    monster(
        entries,
        "create_creature",
        "\"monsters\"",
        """
        "monsters":{"type":"array","minItems":1,"uniqueItems":true,
         "items":{"$ref":"common.schema.json#/$defs/key"}},
        "count":{"type":"integer","minimum":1,"maximum":20},
        "extraPerSlot":{"type":"integer","minimum":0,"maximum":10},
        "vanishesAtZero":{"type":"boolean"},
        "controlSeconds":{"type":"integer","minimum":1,"maximum":31536000},
        "controller":{"enum":["dm","caster"]}
        """);
    monster(
        entries,
        "grant_bonus_action_option",
        "",
        """
        "actions":{"type":"array","minItems":1,"uniqueItems":true,
         "items":{"enum":["dash","disengage","hide","move_and_attack"]}},
        "afterMeleeKill":{"type":"boolean"},"attack":{"type":"string","minLength":1,"maxLength":120}
        """);
  }

  private static void monster(
      Map<String, Entry> entries, String name, String required, String properties) {
    String schema =
        "{\"type\":\"object\",\"additionalProperties\":false,\"required\":[\"type\""
            + (required.isEmpty() ? "" : "," + required)
            + "],\"properties\":{\"type\":{\"const\":\""
            + name
            + "\"}"
            + (properties.isBlank() ? "" : "," + properties.strip())
            + "}}";
    entries.put(name, new Entry(schema, node -> Boolean.TRUE));
  }

  private static final Map<String, Entry> PARTS =
      Map.of(
          "restriction",
              new Entry(
                  """
        {"type":"object","additionalProperties":false,"required":["type","movement"],
         "properties":{"type":{"const":"restriction"},"movement":{"const":"crawl_or_stand"}}}
        """,
                  node -> new Restriction(node.path("movement").asString())),
          "advantage_source",
              new Entry(
                  """
        {"type":"object","additionalProperties":false,
         "required":["type","roll","mode","direction"],
         "properties":{"type":{"const":"advantage_source"},"roll":{"$ref":"#/$defs/rollKind"},
         "mode":{"enum":["advantage","disadvantage"]},"direction":{"enum":["holder","against_holder"]},
         "maxDistance":{"type":"integer","minimum":0},"minDistanceExclusive":{"type":"integer","minimum":0},
         "lineOfSight":{"type":"boolean"}}}
        """,
                  node -> {
                    Long maximum =
                        node.has("maxDistance") ? node.path("maxDistance").longValue() : null;
                    Long minimum =
                        node.has("minDistanceExclusive")
                            ? node.path("minDistanceExclusive").longValue()
                            : null;
                    if (maximum != null && minimum != null && maximum <= minimum) {
                      throw new IllegalArgumentException("Empty distance range");
                    }
                    return new RollAdjustment(
                        node.path("roll").asString(),
                        node.path("mode").asString().equals("advantage")
                            ? RollMode.ADVANTAGE
                            : RollMode.DISADVANTAGE,
                        node.path("direction").asString().equals("against_holder"),
                        minimum,
                        maximum,
                        node.path("lineOfSight").asBoolean(false));
                  }));

  private record FeatureAdvantage(String roll, String activeWhen) {}

  private record SaveEffect(String ability, int dc, String onSuccess) {}

  private record StartFallEffect(int distanceFeet) {}

  private ContentVocabulary() {}

  static String export() {
    Map<String, JsonNode> defs = new TreeMap<>();
    ENUMS.forEach(
        (category, values) ->
            defs.put(category, PackJson.MAPPER.valueToTree(Map.of("enum", values))));
    EFFECTS.forEach((name, entry) -> defs.put("effect-" + name, PackJson.parse(entry.schema())));
    PARTS.forEach((name, entry) -> defs.put("part-" + name, PackJson.parse(entry.schema())));
    return PackJson.MAPPER
            .writerWithDefaultPrettyPrinter()
            .writeValueAsString(
                new TreeMap<>(
                    Map.of(
                        "$schema",
                        "https://json-schema.org/draft/2020-12/schema",
                        "$id",
                        "https://schemas.tabletop-rpg.invalid/content/v1/vocabulary.json",
                        "x-vocabularyVersion",
                        VERSION,
                        "$defs",
                        defs)))
            .replace("\r\n", "\n")
        + "\n";
  }

  static void check(PackLayout.Draft draft, PackSchemas schemas, List<ContentFinding> findings) {
    PackLayout.walk(
        draft.body(),
        "",
        located -> {
          JsonNode node = located.node();
          String pointer = located.pointer();
          if (!node.isObject()) return;
          boolean part = pointer.matches("^/parts/[0-9]+$");
          boolean poisonRepeat =
              draft.kind() == ContentKind.POISON && pointer.matches("^/repeat/onFail/[0-9]+$");
          if (!part && !poisonRepeat && !pointer.matches(".*/effects/[0-9]+$")) return;
          String name = node.path("type").asString("");
          Entry entry = (part ? PARTS : EFFECTS).get(name);
          if (entry == null) {
            findings.add(
                new ContentFinding(
                    draft.file(),
                    pointer + "/type",
                    "CS-VOC-004",
                    "Unknown vocabulary name: " + safeName(name)));
            return;
          }
          int before = findings.size();
          schemas.checkVocabulary(
              (part ? "part-" : "effect-") + name, draft.file(), pointer, node, findings);
          if (findings.size() == before) {
            try {
              entry.read().apply(node);
            } catch (IllegalArgumentException invalid) {
              findings.add(
                  new ContentFinding(draft.file(), pointer, "CS-VOC-008", invalid.getMessage()));
            }
          }
        });
  }

  private static ModifierOperand modifier(JsonNode node) {
    String stat = node.path("stat").asString();
    var operation = ModOp.valueOf(node.path("operation").asString());
    JsonNode value = node.path("value");
    var parts = value.asString().split("/");
    int numerator = value.isIntegralNumber() ? value.intValue() : Integer.parseInt(parts[0]);
    int denominator = value.isIntegralNumber() ? 1 : Integer.parseInt(parts[1]);
    if (Math.abs(numerator) > 1000 || denominator < 1 || denominator > 1000) {
      throw new IllegalArgumentException(
          "Modifier ratio components must be within the pack limits");
    }
    Ratio ratio = new Ratio(numerator, denominator);
    if (Modifier.isIntegerStat(stat) && operation != ModOp.MULTIPLY && !ratio.isInteger()) {
      throw new IllegalArgumentException(
          "This operation on an integer stat requires a whole operand");
    }
    if (operation == ModOp.MULTIPLY && ratio.numerator() < 0) {
      throw new IllegalArgumentException("A multiplier cannot be negative");
    }
    if (!statKey(stat)) {
      throw new IllegalArgumentException("Unregistered stat key: " + safeName(stat));
    }
    return new ModifierOperand(stat, operation, ratio);
  }

  private static boolean statKey(String key) {
    if (names("ac speed hp_max crit_threshold attacks_per_action jump_distance climb_speed")
        .contains(key)) return true;
    for (String skill : SKILLS) {
      if (key.equals("skill:" + skill) || key.equals("skill:" + skill + ":prof_multiplier"))
        return true;
    }
    return Arrays.stream(com.github.sbadolankaur.rpg.engine.kernel.Ability.values())
            .anyMatch(ability -> key.equals(ability.statKey()))
        || ENUMS.get("ability").stream().anyMatch(ability -> key.equals("save:" + ability))
        || key.matches("(attack|damage):(melee_weapon|ranged_weapon|melee_spell|ranged_spell|all)");
  }

  static boolean knows(String category, String value) {
    return ENUMS.getOrDefault(category, List.of()).contains(value);
  }

  static String safeName(String value) {
    return value.substring(0, Math.min(value.length(), 80)).replaceAll("[\\p{Cf}\\p{Cc}]", "?");
  }

  private static List<String> names(String values) {
    return List.of(values.split(" "));
  }

  private record FeatureAmount(String value) {}

  private record Entry(String schema, Function<JsonNode, Object> read) {}

  record Restriction(String movement) {}

  record RollAdjustment(
      String roll,
      RollMode mode,
      boolean againstHolder,
      Long minExclusive,
      Long maxInclusive,
      boolean requiresSight) {}

  record ModifierOperand(String stat, ModOp operation, Ratio value) {}
}
