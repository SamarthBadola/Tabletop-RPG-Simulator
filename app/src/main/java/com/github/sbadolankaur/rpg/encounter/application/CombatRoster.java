package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.character.application.CharacterSheets.View;
import com.github.sbadolankaur.rpg.character.application.Characters;
import com.github.sbadolankaur.rpg.character.application.ResourceRecharge;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore;
import com.github.sbadolankaur.rpg.character.persistence.SpellBooks;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.DeathMode;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.combat.Exhaustion;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.dice.RandomSource;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.SettingsView;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Recharge;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Trigger;
import com.github.sbadolankaur.rpg.engine.vision.Senses;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class CombatRoster {
  private static final Set<String> OFF_HAND_DAMAGE_EFFECTS =
      Set.of("off_hand_ability_damage", "two_weapon_fighting");

  private final Campaigns campaigns;
  private final Characters characters;
  private final CharacterStore characterStore;
  private final SpellBooks books;
  private final JsonMapper json;

  CombatRoster(
      Campaigns campaigns,
      Characters characters,
      CharacterStore characterStore,
      JsonMapper json,
      SpellBooks books) {
    this.campaigns = campaigns;
    this.characters = characters;
    this.characterStore = characterStore;
    this.books = books;
    this.json = json;
  }

  void saveInventoryItem(Creature creature, CharacterStore.Item item) {
    characterStore.saveInventoryItem(creature.entry().character(), item);
  }

  void groundItem(UUID encounter, UUID id, CharacterStore.Item item, Cell square) {
    characterStore.groundItem(encounter, id, item, square);
  }

  List<CharacterStore.GroundItem> mappedGroundItems(UUID encounter) {
    return characterStore.mappedGroundItems(encounter);
  }

  boolean dropOnMap(Creature creature, UUID item, UUID encounter, Cell square) {
    return characterStore.dropOnMap(creature.entry().character(), item, encounter, square);
  }

  boolean groundItemLight(
      UUID encounter, UUID item, com.github.sbadolankaur.rpg.engine.equipment.ItemLight light) {
    return characterStore.groundItemLight(encounter, item, light);
  }

  boolean pickUpFromMap(UUID encounter, UUID item, Creature creature) {
    return characterStore.pickUpFromMap(encounter, item, creature.entry().character());
  }

  void groundCorrosion(UUID encounter, UUID item, int corrosion) {
    characterStore.groundCorrosion(encounter, item, corrosion);
  }

  boolean removeGroundItem(UUID encounter, UUID item) {
    return characterStore.removeGroundItem(encounter, item);
  }

  void requireCarryCapacity(UUID campaign, UUID dm, Creature creature, CharacterStore.Item item) {
    characters.requireCarryCapacity(
        campaign, dm, creature.entry().character(), item.key(), item.quantity());
  }

  List<SpellBooks.Selection> spells(Creature creature) {
    var character = creature.entry().character();
    return character == null ? List.of() : books.selections(character);
  }

  boolean proficientArmor(UUID campaign, Creature creature, ContentSet content) {
    var character = creature.entry().character();
    if (character == null) return true;
    return proficientArmor(
        characterStore.read(
            characterStore
                .findPlayable(campaign, character)
                .orElseThrow(() -> new CampaignException(CampaignException.Code.NOT_FOUND))),
        content);
  }

  static boolean proficientArmor(CharacterStore.State state, ContentSet content) {
    var trained =
        state.proficiencies().stream()
            .filter(proficiency -> "armor".equals(proficiency.kind()))
            .map(CharacterStore.Proficiency::key)
            .collect(Collectors.toSet());
    return state.inventory().stream()
        .filter(item -> item.slot() != null)
        .map(item -> content.find("item", item.key()).orElseThrow().fields())
        .allMatch(
            item ->
                switch ((String) item.get("category")) {
                  case "shield" -> trained.contains("shield") || trained.contains("shields");
                  case "armor" ->
                      trained.contains(
                          switch (com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text(
                              com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object(
                                  item.get("armorData")),
                              "dexterity")) {
                            case "none" -> "heavy";
                            case "capped" -> "medium";
                            default -> "light";
                          });
                  default -> true;
                });
  }

  ContentSet content(UUID campaign, UUID actor) {
    return campaigns.contentFor(campaign, actor);
  }

  JsonNode monster(ContentSet content, String key) {
    return content
        .find("monster", key)
        .map(definition -> json.<JsonNode>valueToTree(definition.fields()))
        .orElseThrow(() -> new CampaignException(Code.PACK_NOT_ENABLED));
  }

  Creature load(UUID campaign, UUID actor, Entry entry, ContentSet content) {
    return entry.character() != null
        ? player(campaign, actor, entry, content)
        : npc(entry, content);
  }

  Creature load(
      UUID campaign, UUID actor, Entry entry, ContentSet content, SettingsView effective) {
    if (entry.character() == null) return npc(entry, content);
    return player(
        campaign,
        entry,
        content,
        characters.combatSheet(campaign, actor, entry.character(), content, effective));
  }

  Map<String, Recharge> recharge(
      UUID campaign,
      UUID actor,
      Creature creature,
      ContentSet content,
      SettingsView settings,
      Trigger trigger,
      RandomSource random) {
    if (creature.entry().character() == null
        || creature.resources().values().stream().noneMatch(used -> used > 0)) return Map.of();
    var sheet =
        characters.combatSheet(campaign, actor, creature.entry().character(), content, settings);
    var restored = new java.util.TreeMap<String, Recharge>();
    new java.util.TreeMap<>(creature.resources())
        .forEach(
            (key, used) -> {
              if (used == 0) return;
              var rule = ResourceRecharge.rules(content, sheet, key).get(trigger);
              if (rule == null) return;
              var recharge = RestResolver.evaluateRecharge(used, rule, random);
              if (recharge.recordable()) restored.put(key, recharge);
            });
    return restored;
  }

  private Creature player(UUID campaign, UUID actor, Entry entry, ContentSet content) {
    return player(campaign, entry, content, characters.sheet(campaign, actor, entry.character()));
  }

  private Creature player(UUID campaign, Entry entry, ContentSet content, View sheet) {
    var details = characterStore.combatMetadata(entry.character());
    var state =
        sheet.currentHp() > 0
            ? State.ALIVE
            : details.failures() == 3
                ? State.DEAD
                : details.recoveryAt() != null ? State.STABLE : State.DYING;
    var health =
        new CombatHealth(
            sheet.currentHp(),
            sheet.maximumHp(),
            sheet.temporaryHp(),
            state,
            state == State.DYING ? details.successes() : 0,
            state == State.DYING ? details.failures() : state == State.DEAD ? 3 : 0);
    var conditionKeys = Set.copyOf(sheet.baseConditionKeys());
    var abilities = new EnumMap<Ability, Integer>(Ability.class);
    var saves = new EnumMap<Ability, Integer>(Ability.class);
    sheet
        .abilities()
        .forEach(
            (ability, score) -> {
              abilities.put(ability, score.modifier());
              saves.put(ability, score.save());
            });
    var species =
        content
            .find(
                "species", characterStore.find(campaign, entry.character()).orElseThrow().species())
            .map(def -> def.fields())
            .orElse(Map.of());
    String size = String.valueOf(species.getOrDefault("size", "medium"));
    int swim = species.get("swimSpeed") instanceof Number speed ? speed.intValue() : 0;
    Map<String, Integer> resources = new TreeMap<>();
    sheet.resources().forEach(resource -> resources.put(resource.key(), resource.used()));
    return new Creature(
        entry,
        sheet.name(),
        details.owner(),
        sheet.armorClass(),
        sheet.initiative(),
        sheet.baseSpeed(),
        swim,
        sheet.baseMaximumHp(),
        sheet.inventory().stream().anyMatch(item -> "ARMOR".equals(item.slot())),
        sheet.heavilyEncumbered(),
        sheet.attacksPerAction(),
        size,
        new Vitals(
            health,
            details.recoveryAt(),
            conditionKeys,
            details.effects(),
            details.exhaustion(),
            details.inspiration(),
            details.recoveryOrder()),
        abilities,
        saves,
        sheet.skills(),
        sheet.skills().getOrDefault("perception", abilities.get(Ability.WIS)),
        wearsNoisyArmor(sheet, content),
        playerAttacks(sheet, content),
        resources,
        List.of(),
        Set.of(),
        DeathMode.PLAYER,
        sheet.features().stream().map(view -> view.key()).collect(Collectors.toUnmodifiableSet()),
        sheet.inventory().stream()
            .anyMatch(item -> "OFF_HAND".equals(item.slot()) && "shield".equals(item.category())),
        sheet.classes().stream()
            .collect(Collectors.toUnmodifiableMap(line -> line.key(), line -> line.level())),
        sheet.senses());
  }

  private boolean wearsNoisyArmor(View sheet, ContentSet content) {
    return sheet.inventory().stream()
        .filter(item -> "ARMOR".equals(item.slot()))
        .flatMap(item -> content.find("item", item.key()).stream())
        .anyMatch(
            item ->
                json.<JsonNode>valueToTree(item.fields())
                    .path("armorData")
                    .path("stealthDisadvantage")
                    .asBoolean(false));
  }

  private List<AttackOption> playerAttacks(View sheet, ContentSet content) {
    var options = new ArrayList<AttackOption>();
    var main =
        sheet.inventory().stream()
            .filter(
                item ->
                    item.category().equals("weapon")
                        && ("MAIN_HAND".equals(item.slot()) || "BOTH_HANDS".equals(item.slot())))
            .findFirst()
            .orElse(null);
    var mainData = main == null ? json.createObjectNode() : weapon(content, main.key());
    for (var line : sheet.attacks()) {
      boolean thrown = line.name().endsWith(" (thrown)");
      boolean ranged = thrown || mainData.path("kind").asString().equals("ranged");
      int reach = contains(mainData.path("properties"), "reach") ? 10 : 5;
      var range = mainData.path("range");
      boolean light =
          contains(mainData.path("properties"), "light") && !"BOTH_HANDS".equals(main.slot());
      String key = main == null ? "unarmed" : main.key() + (thrown ? "-thrown" : "");
      options.add(
          new AttackOption(
                  key,
                  line.name(),
                  line.attackBonus(),
                  line.criticalOn(),
                  ranged,
                  ranged ? range.path("normal").asInt(5) : reach,
                  ranged ? range.path("long").asInt(range.path("normal").asInt(5)) : reach,
                  light,
                  false,
                  main != null && main.magical(),
                  mainData.path("special").asString().equals("net")
                      ? List.of()
                      : List.of(new DamageDice(line.damage(), line.damageType())),
                  equipment(main, mainData, ranged, thrown))
              .usingAbility(weaponAbility(sheet, mainData)));
    }
    if (main != null) {
      boolean twoHanded = "BOTH_HANDS".equals(main.slot());
      boolean otherHandFree =
          sheet.inventory().stream().noneMatch(item -> "OFF_HAND".equals(item.slot()));
      if (!twoHanded && otherHandFree && mainData.has("versatileDamage")) {
        var one = options.getFirst();
        String dice =
            one.damage()
                .getFirst()
                .notation()
                .replaceFirst(
                    "^" + java.util.regex.Pattern.quote(mainData.path("damage").asString()),
                    mainData.path("versatileDamage").asString());
        options.add(
            new AttackOption(
                    main.key() + "-two-handed",
                    main.name() + " (two hands)",
                    one.bonus(),
                    one.criticalOn(),
                    false,
                    one.normalRange(),
                    one.longRange(),
                    false,
                    false,
                    one.magical(),
                    List.of(new DamageDice(dice, one.damage().getFirst().type())),
                    one.equipment())
                .usingAbility(one.ability()));
      }
    }
    for (var item : sheet.inventory()) {
      var data =
          item.category().equals("weapon") ? weapon(content, item.key()) : json.createObjectNode();
      var properties = data.path("properties");
      boolean held =
          "MAIN_HAND".equals(item.slot())
              || "OFF_HAND".equals(item.slot())
              || "BOTH_HANDS".equals(item.slot());
      if (held && !item.category().equals("shield")) {
        int str = sheet.abilities().get(Ability.STR).modifier();
        if (!item.category().equals("weapon") || data.path("kind").asString().equals("ranged"))
          options.add(
              new AttackOption(
                      item.key() + "-improvised",
                      item.name() + " (improvised)",
                      str,
                      20,
                      false,
                      5,
                      5,
                      false,
                      false,
                      false,
                      List.of(new DamageDice("1d4" + signed(str), "bludgeoning")))
                  .usingAbility(Ability.STR));
        if (!contains(properties, "thrown")
            && ThrownItems.throwRule(content.find("item", item.key()).orElseThrow().fields())
                .isEmpty())
          options.add(
              new AttackOption(
                      item.key() + "-improvised-thrown",
                      item.name() + " (improvised, thrown)",
                      str,
                      20,
                      true,
                      20,
                      60,
                      false,
                      false,
                      false,
                      List.of(new DamageDice("1d4" + signed(str), "bludgeoning")),
                      new EquipmentAttack(item.id(), null, true, false, false, false, false, false))
                  .usingAbility(Ability.STR));
      }
      if (item.slot() != null || item.container() != null || !contains(properties, "thrown"))
        continue;
      int ability = sheet.abilities().get(Ability.STR).modifier();
      if (contains(properties, "finesse"))
        ability = Math.max(ability, sheet.abilities().get(Ability.DEX).modifier());
      if (data.path("kind").asString().equals("ranged") && !contains(properties, "finesse"))
        ability = sheet.abilities().get(Ability.DEX).modifier();
      var range = data.path("range");
      var use = equipment(item, data, true, true);
      options.add(
          new AttackOption(
                  item.key() + "-thrown",
                  item.name() + " (thrown)",
                  ability
                      + (sheet.weaponTraining().contains(data.path("proficiencyGroup").asString())
                              || sheet.weaponTraining().contains(item.key())
                          ? sheet.proficiency()
                          : 0),
                  sheet.attacks().getFirst().criticalOn(),
                  true,
                  range.path("normal").asInt(),
                  range.path("long").asInt(),
                  false,
                  false,
                  false,
                  use.net()
                      ? List.of()
                      : List.of(
                          new DamageDice(
                              data.path("damage").asString() + signed(ability),
                              data.path("damageType").asString())),
                  use)
              .usingAbility(weaponAbility(sheet, data)));
    }
    if (contains(mainData.path("properties"), "light")
        && mainData.path("kind").asString().equals("melee")) {
      boolean style =
          sheet.features().stream()
              .anyMatch(
                  feature ->
                      content.find("feature", feature.key()).stream()
                          .anyMatch(
                              definition ->
                                  json.<JsonNode>valueToTree(definition.fields())
                                      .path("effects")
                                      .valueStream()
                                      .anyMatch(
                                          effect ->
                                              OFF_HAND_DAMAGE_EFFECTS.contains(
                                                  effect.path("type").asString()))));
      for (var item : sheet.inventory()) {
        if (!item.category().equals("weapon") || !"OFF_HAND".equals(item.slot())) continue;
        var data = weapon(content, item.key());
        if (!contains(data.path("properties"), "light")
            || !data.path("kind").asString().equals("melee")) continue;
        int ability = sheet.abilities().get(Ability.STR).modifier();
        if (contains(data.path("properties"), "finesse"))
          ability = Math.max(ability, sheet.abilities().get(Ability.DEX).modifier());
        int modifier = CombatRolls.offHandModifier(ability, style);
        String notation = data.path("damage").asString() + (modifier >= 0 ? "+" : "") + modifier;
        int critical = sheet.attacks().getFirst().criticalOn();
        var damage = List.of(new DamageDice(notation, data.path("damageType").asString()));
        options.add(
            new AttackOption(
                    item.key() + "-off-hand",
                    item.name() + " (off hand)",
                    sheet.proficiency() + ability,
                    critical,
                    false,
                    5,
                    5,
                    false,
                    true,
                    false,
                    damage,
                    EquipmentAttack.NONE.exempt(data.path("underwaterMelee").asBoolean()))
                .usingAbility(weaponAbility(sheet, data)));
        if (contains(data.path("properties"), "thrown")) {
          var range = data.path("range");
          options.add(
              new AttackOption(
                      item.key() + "-off-hand-thrown",
                      item.name() + " (off hand, thrown)",
                      sheet.proficiency() + ability,
                      critical,
                      true,
                      range.path("normal").asInt(),
                      range.path("long").asInt(),
                      false,
                      true,
                      false,
                      damage,
                      equipment(item, data, true, true))
                  .usingAbility(weaponAbility(sheet, data)));
        }
      }
    }
    if (options.stream().noneMatch(option -> option.key().equals("unarmed"))) {
      int strength = sheet.abilities().get(Ability.STR).modifier();
      options.add(
          new AttackOption(
                  "unarmed",
                  "Unarmed strike",
                  strength + sheet.proficiency(),
                  20,
                  false,
                  5,
                  5,
                  false,
                  false,
                  false,
                  List.of(new DamageDice(Integer.toString(1 + strength), "bludgeoning")))
              .usingAbility(Ability.STR));
    }
    return List.copyOf(options);
  }

  private static Ability weaponAbility(View sheet, JsonNode data) {
    if (contains(data.path("properties"), "finesse")) {
      return sheet.abilities().get(Ability.DEX).modifier()
              > sheet.abilities().get(Ability.STR).modifier()
          ? Ability.DEX
          : Ability.STR;
    }
    return data.path("kind").asString().equals("ranged") ? Ability.DEX : Ability.STR;
  }

  private static String signed(int modifier) {
    return (modifier < 0 ? "" : "+") + modifier;
  }

  private static EquipmentAttack equipment(
      com.github.sbadolankaur.rpg.character.application.CharacterSheets.InventoryLine item,
      JsonNode data,
      boolean ranged,
      boolean thrown) {
    if (item == null) return EquipmentAttack.NONE;
    var properties = data.path("properties");
    String special = data.path("special").asString();
    boolean net = special.equals("net");
    return new EquipmentAttack(
        item.id(),
        ranged && contains(properties, "ammunition")
            ? data.path("ammunitionKey").asString(null)
            : null,
        thrown || net || ranged && contains(properties, "thrown"),
        ranged && contains(properties, "loading") || net,
        contains(properties, "heavy"),
        special.equals("lance"),
        net,
        item.silvered(),
        data.path(ranged ? "underwaterRanged" : "underwaterMelee").asBoolean());
  }

  private JsonNode weapon(ContentSet content, String key) {
    return json.<JsonNode>valueToTree(content.find("item", key).orElseThrow().fields())
        .path("weaponData");
  }

  private Creature npc(Entry entry, ContentSet content) {
    JsonNode monster = monster(content, entry.monster());
    var abilities = new EnumMap<Ability, Integer>(Ability.class);
    var saves = new EnumMap<Ability, Integer>(Ability.class);
    for (Ability ability : Ability.values()) {
      String key = ability.name().toLowerCase(Locale.ROOT);
      int modifier = Math.floorDiv(monster.path("abilities").path(key).asInt(10) - 10, 2);
      abilities.put(ability, modifier);
      saves.put(ability, monster.path("saves").path(key).asInt(modifier));
    }
    List<AttackOption> attacks = new ArrayList<>();
    int count = 0;
    for (var action : monster.path("actions")) {
      var attack = action.path("attack");
      if (attack.isMissingNode()) continue;
      attacks.add(
          MonsterActions.attack(
              content,
              entry.monster() + "-attack-" + count++,
              json.convertValue(action, Map.class),
              Integer.parseInt(attack.path("bonus").asString())));
    }
    var modifiers =
        monster
            .path("damageModifiers")
            .valueStream()
            .map(
                value ->
                    new Defense(
                        value.path("kind").asString(),
                        value
                            .path("types")
                            .valueStream()
                            .map(JsonNode::asString)
                            .collect(Collectors.toSet()),
                        value.path("unless").asString()))
            .toList();
    Map<String, Integer> skills = new TreeMap<>();
    monster
        .path("skills")
        .properties()
        .forEach(pair -> skills.put(pair.getKey(), pair.getValue().asInt()));
    JsonNode form = formNode(monster, entry.state().form());
    var speeds = (form.path("speeds").isMissingNode() ? monster : form).path("speeds");
    return new Creature(
        entry,
        monster.path("name").asString(),
        null,
        (form.path("ac").isMissingNode() ? monster : form).path("ac").path("value").asInt(),
        abilities.get(Ability.DEX),
        speeds.path("walk").asInt(),
        speeds.path("swim").asInt(),
        monster.path("hp").path("average").asInt(),
        true,
        false,
        1,
        monster.path("size").asString(),
        entry.npcVitals(),
        abilities,
        saves,
        skills,
        monster
                .path("senses")
                .path("passivePerception")
                .asInt(10 + skills.getOrDefault("perception", abilities.get(Ability.WIS)))
            - 10,
        false,
        attacks,
        Map.of(),
        modifiers,
        monster
            .path("conditionImmunities")
            .valueStream()
            .map(JsonNode::asString)
            .collect(Collectors.toUnmodifiableSet()),
        entry.tactics().deathMode() == null ? DeathMode.DIE_AT_ZERO : entry.tactics().deathMode(),
        bonusActionMoves(monster),
        false,
        Map.of(),
        senses(monster.path("senses")));
  }

  /** Nimble Escape and its kind (RS-MON-017): a bonus-action Disengage or Hide. */
  private static Set<String> bonusActionMoves(JsonNode monster) {
    var moves = new java.util.TreeSet<String>();
    for (var trait : monster.path("traits"))
      for (var effect : trait.path("effects"))
        if (effect.path("type").asString().equals("grant_bonus_action_option"))
          for (var action : effect.path("actions")) {
            String name = action.asString();
            if (name.equals("disengage") || name.equals("hide")) moves.add("monster:bonus-" + name);
          }
    return Set.copyOf(moves);
  }

  /** The form's own armor class and speeds replace the base ones; nothing else changes (E-124). */
  private static JsonNode formNode(JsonNode monster, String key) {
    for (var form : monster.path("forms")) if (form.path("key").asString().equals(key)) return form;
    return tools.jackson.databind.node.MissingNode.getInstance();
  }

  void writePlayer(Creature current, Vitals next) {
    UUID player = current.entry().character();
    var health = next.health();
    characterStore.combatVitals(
        player,
        health.current(),
        health.temporary(),
        health.successes(),
        health.failures(),
        next.recoveryAt(),
        next.exhaustion(),
        next.effects(),
        next.inspiration(),
        next.recoveryOrder());
    if (health.state() == State.DEAD && current.vitals().health().state() != State.DEAD)
      characterStore.endAttunements(player);
    for (String key : current.vitals().conditions()) {
      if (!next.conditions().contains(key)) characterStore.condition(player, key, false);
    }
    for (String key : next.conditions()) {
      if (!current.vitals().conditions().contains(key)) characterStore.condition(player, key, true);
    }
  }

  boolean alwaysPassReaction(Creature creature, String feature) {
    var id = creature.entry().character();
    return id != null && characterStore.alwaysPassReaction(id, feature);
  }

  Map<Integer, Integer> spentSlots(Creature creature) {
    return creature.entry().character() == null
        ? MonsterSpellcasting.spent(creature.entry())
        : characterStore.spentSlots(creature.entry().character());
  }

  void spellSlot(Creature creature, int level, int used) {
    characterStore.spellSlot(creature.entry().character(), level, used);
  }

  void setResource(Creature creature, String key, int used) {
    if (!creature.resources().containsKey(key) || used < 0 || used > creature.resourceLimit(key))
      throw new CampaignException(Code.VALIDATION_FAILED);
    characterStore.resource(creature.entry().character(), key, used);
  }

  List<CharacterStore.Item> inventory(Creature creature) {
    UUID character = creature.entry().character();
    return character == null ? List.of() : characterStore.inventory(character);
  }

  void itemQuantity(Creature creature, CharacterStore.Item item, int quantity) {
    characterStore.inventoryQuantity(creature.entry().character(), item, quantity);
  }

  Map<UUID, String> equipment(Creature creature) {
    UUID character = creature.entry().character();
    return character == null ? Map.of() : characterStore.equippedSlots(character);
  }

  void restoreEquipment(Creature creature, Map<UUID, String> slots) {
    if (creature.entry().character() != null)
      characterStore.equip(creature.entry().character(), slots);
  }

  void dropHeld(Creature creature) {
    if (creature.entry().character() != null) {
      characterStore.dropHeld(creature.entry().character());
    }
  }

  private static Senses senses(JsonNode values) {
    return new Senses(
        values.path("darkvision").asInt(),
        values.path("blindsight").asInt(),
        values.path("tremorsense").asInt(),
        values.path("truesight").asInt());
  }

  private static boolean contains(JsonNode values, String value) {
    return values.valueStream().anyMatch(element -> element.asString().equals(value));
  }

  record Creature(
      Entry entry,
      String name,
      UUID owner,
      int armor,
      int initiative,
      int baseSpeed,
      int swimSpeed,
      int baseMaximumHp,
      boolean wearsArmor,
      boolean heavilyEncumbered,
      int attacksPerAction,
      String size,
      Vitals vitals,
      Map<Ability, Integer> abilities,
      Map<Ability, Integer> saves,
      Map<String, Integer> skills,
      int passivePerceptionBonus,
      boolean noisyArmor,
      List<AttackOption> attacks,
      Map<String, Integer> resources,
      List<Defense> defenses,
      Set<String> immunities,
      DeathMode deathMode,
      Set<String> features,
      boolean shield,
      Map<String, Integer> classLevels,
      Senses senses) {
    int resourceLimit(String key) {
      return switch (key) {
        case "srd-5.1:action-surge-uses" -> classLevel("srd-5.1:fighter") >= 17 ? 2 : 1;
        case "srd-5.1:bardic-inspiration-uses" -> Math.max(1, abilities.get(Ability.CHA));
        case "srd-5.1:lay-on-hands-pool" -> 5 * classLevel("srd-5.1:paladin");
        default -> 1;
      };
    }

    int classLevel(String key) {
      return classLevels.getOrDefault(key, 0);
    }

    Creature withState(Entry next, Vitals state, Map<String, Integer> spent) {
      return new Creature(
          next,
          name,
          owner,
          armor,
          initiative,
          baseSpeed,
          swimSpeed,
          baseMaximumHp,
          wearsArmor,
          heavilyEncumbered,
          attacksPerAction,
          size,
          state,
          abilities,
          saves,
          skills,
          passivePerceptionBonus,
          noisyArmor,
          attacks,
          spent,
          defenses,
          immunities,
          deathMode,
          features,
          shield,
          classLevels,
          senses);
    }

    Set<String> conditions() {
      var keys = new HashSet<>(vitals.conditions());
      entry.tactics().conditions().forEach(condition -> keys.add(condition.key()));
      vitals.effects().stream()
          .filter(effect -> !effect.internal())
          .forEach(condition -> keys.add(condition.key()));
      if (vitals.health().state() != State.ALIVE) keys.add(CombatConditions.UNCONSCIOUS);
      return keys;
    }

    int abilityCheck(Ability ability) {
      int value = abilities.get(ability);
      if (!features.contains("srd-5.1:jack-of-all-trades")) return value;
      int level = classLevels.values().stream().mapToInt(Integer::intValue).sum();
      return value + com.github.sbadolankaur.rpg.engine.kernel.ProficiencyBonus.forLevel(level) / 2;
    }

    int speed() {
      if (conditions().contains(SpellFocus.LETHARGY)) return 0;
      int speed =
          CombatConditions.speed(Exhaustion.speed(baseSpeed, vitals.exhaustion()), conditions());
      if (conditions().contains(SpellConditions.FROSTED)) speed = Math.max(0, speed - 10);
      if (conditions().contains(SpellConditions.SLOWED)) speed /= 2;
      return conditions().contains(SpellFocus.HASTED) ? Math.multiplyExact(speed, 2) : speed;
    }

    boolean incapacitated() {
      return CombatConditions.incapacitated(conditions());
    }
  }

  record AttackOption(
      String key,
      String label,
      int bonus,
      int criticalOn,
      boolean ranged,
      int normalRange,
      int longRange,
      boolean light,
      boolean offHand,
      boolean magical,
      List<DamageDice> damage,
      EquipmentAttack equipment,
      boolean spellAttack,
      Ability ability) {
    AttackOption usingAbility(Ability selected) {
      return new AttackOption(
          key,
          label,
          bonus,
          criticalOn,
          ranged,
          normalRange,
          longRange,
          light,
          offHand,
          magical,
          damage,
          equipment,
          spellAttack,
          selected);
    }

    AttackOption(
        String key,
        String label,
        int bonus,
        int criticalOn,
        boolean ranged,
        int normalRange,
        int longRange,
        boolean light,
        boolean offHand,
        boolean magical,
        List<DamageDice> damage,
        EquipmentAttack equipment,
        boolean spellAttack) {
      this(
          key,
          label,
          bonus,
          criticalOn,
          ranged,
          normalRange,
          longRange,
          light,
          offHand,
          magical,
          damage,
          equipment,
          spellAttack,
          null);
    }

    AttackOption(
        String key,
        String label,
        int bonus,
        int criticalOn,
        boolean ranged,
        int normalRange,
        int longRange,
        boolean light,
        boolean offHand,
        boolean magical,
        List<DamageDice> damage,
        EquipmentAttack equipment) {
      this(
          key,
          label,
          bonus,
          criticalOn,
          ranged,
          normalRange,
          longRange,
          light,
          offHand,
          magical,
          damage,
          equipment,
          false);
    }

    AttackOption(
        String key,
        String label,
        int bonus,
        int criticalOn,
        boolean ranged,
        int normalRange,
        int longRange,
        boolean light,
        boolean offHand,
        boolean magical,
        List<DamageDice> damage) {
      this(
          key,
          label,
          bonus,
          criticalOn,
          ranged,
          normalRange,
          longRange,
          light,
          offHand,
          magical,
          damage,
          EquipmentAttack.NONE);
    }
  }

  record EquipmentAttack(
      UUID item,
      String ammunition,
      boolean thrown,
      boolean limited,
      boolean heavy,
      boolean lance,
      boolean net,
      boolean silvered,
      boolean underwaterExempt) {
    EquipmentAttack(
        UUID item,
        String ammunition,
        boolean thrown,
        boolean limited,
        boolean heavy,
        boolean lance,
        boolean net,
        boolean silvered) {
      this(item, ammunition, thrown, limited, heavy, lance, net, silvered, false);
    }

    EquipmentAttack exempt(boolean value) {
      return new EquipmentAttack(
          item, ammunition, thrown, limited, heavy, lance, net, silvered, value);
    }

    static final EquipmentAttack NONE =
        new EquipmentAttack(null, null, false, false, false, false, false, false);
  }

  record DamageDice(String notation, String type) {}

  record Defense(String kind, Set<String> types, String unless) {
    boolean applies(String type, boolean magical) {
      return types.contains(type) && !(magical && unless.equals("magical"));
    }
  }
}
