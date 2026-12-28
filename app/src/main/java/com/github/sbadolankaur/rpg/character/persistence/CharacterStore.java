package com.github.sbadolankaur.rpg.character.persistence;

import com.github.sbadolankaur.rpg.engine.character.AbilityGeneration;
import com.github.sbadolankaur.rpg.engine.combat.BardicInspiration;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.equipment.ItemLight;
import com.github.sbadolankaur.rpg.engine.equipment.ItemLight.Facing;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class CharacterStore {
  private static final String HEADER =
      """
        SELECT id, campaign_id, owner_id, name, species_key, background_key, fighting_style_key,
               hp_current, hp_temp, copper, silver, electrum, gold, platinum, xp, portrait_asset_id
        FROM player_character
        """;
  private final JdbcClient jdbc;
  private final JsonMapper json;

  CharacterStore(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  public List<Header> list(UUID campaign, UUID actor, boolean dm) {
    return jdbc.sql(
            HEADER
                + " WHERE campaign_id = ? AND held_owner_username IS NULL AND (? OR owner_id = ?) ORDER BY name, id")
        .params(campaign, dm, actor)
        .query(CharacterStore::header)
        .list();
  }

  public Optional<Header> findPlayable(UUID campaign, UUID character) {
    return jdbc.sql(HEADER + " WHERE campaign_id = ? AND id = ? AND held_owner_username IS NULL")
        .params(campaign, character)
        .query(CharacterStore::header)
        .optional();
  }

  public Optional<Header> find(UUID campaign, UUID character) {
    return jdbc.sql(HEADER + " WHERE campaign_id = ? AND id = ?")
        .params(campaign, character)
        .query(CharacterStore::header)
        .optional();
  }

  public State read(Header header) {
    UUID id = header.id();
    var abilities = new EnumMap<Ability, Integer>(Ability.class);
    jdbc.sql("SELECT ability, score FROM pc_ability WHERE player_character_id = ?")
        .param(id)
        .query(
            (row, index) ->
                Map.entry(Ability.valueOf(row.getString("ability")), row.getInt("score")))
        .list()
        .forEach(score -> abilities.put(score.getKey(), score.getValue()));
    var earned = new EnumMap<Ability, Integer>(Ability.class);
    jdbc.sql(
            "SELECT increases::text FROM pc_asi WHERE player_character_id = ? ORDER BY class_level")
        .param(id)
        .query(String.class)
        .list()
        .forEach(
            value ->
                json.readValue(value, new TypeReference<Map<Ability, Integer>>() {})
                    .forEach((ability, amount) -> earned.merge(ability, amount, Integer::sum)));
    List<ClassLevel> classes =
        jdbc.sql(
                """
            SELECT class_key, subclass_key, level FROM pc_class WHERE player_character_id = ? ORDER BY class_key
            """)
            .param(id)
            .query(
                (row, index) -> new ClassLevel(row.getString(1), row.getString(2), row.getInt(3)))
            .list();
    List<Integer> levels =
        jdbc.sql(
                """
            SELECT raw_hit_points FROM pc_class_level WHERE player_character_id = ? ORDER BY character_level
            """)
            .param(id)
            .query(Integer.class)
            .list();
    var spentHitDice =
        jdbc.sql(
                """
            SELECT die_size, spent FROM pc_hit_dice WHERE player_character_id = ? ORDER BY die_size
            """)
            .param(id)
            .query((row, index) -> new SpentHitDice(row.getInt(1), row.getInt(2)))
            .list();
    List<Proficiency> proficiencies =
        jdbc.sql(
                """
            SELECT kind, key, source FROM pc_proficiency WHERE player_character_id = ? ORDER BY kind, key, source
            """)
            .param(id)
            .query(
                (row, index) ->
                    new Proficiency(row.getString(1), row.getString(2), row.getString(3)))
            .list();
    List<Item> inventory = inventory(id);
    List<Resource> resources =
        jdbc.sql(
                """
            SELECT resource_key, used FROM pc_resource WHERE player_character_id = ? ORDER BY resource_key
            """)
            .param(id)
            .query((row, index) -> new Resource(row.getString(1), row.getInt(2)))
            .list();
    List<String> conditions =
        jdbc.sql(
                """
            SELECT condition_key FROM pc_condition WHERE player_character_id = ? ORDER BY condition_key
            """)
            .param(id)
            .query(String.class)
            .list();
    List<String> feats =
        jdbc.sql(
                """
                SELECT feat_key FROM pc_asi
                WHERE player_character_id = ? AND feat_key IS NOT NULL ORDER BY feat_key
                """)
            .param(id)
            .query(String.class)
            .list();
    return new State(
        header,
        Map.copyOf(abilities),
        Map.copyOf(earned),
        classes,
        levels,
        spentHitDice,
        proficiencies,
        inventory,
        resources,
        conditions,
        feats,
        grantFor(id).orElse(null),
        combatMetadata(id));
  }

  public void create(
      Header character,
      String classKey,
      int hitDie,
      Map<Ability, Integer> scores,
      List<Proficiency> proficiencies,
      List<Item> inventory,
      List<String> resources) {
    jdbc.sql(
            """
            INSERT INTO player_character (id,campaign_id,owner_id,name,species_key,background_key,
                fighting_style_key,hp_current,copper,silver,electrum,gold,platinum)
            VALUES (:id,:campaign,:owner,:name,:species,:background,:style,:hp,:copper,:silver,:electrum,:gold,:platinum)
            """)
        .param("id", character.id())
        .param("campaign", character.campaign())
        .param("owner", character.owner())
        .param("name", character.name())
        .param("species", character.species())
        .param("background", character.background())
        .param("style", character.style())
        .param("hp", character.hp())
        .param("copper", character.coins().copper())
        .param("silver", character.coins().silver())
        .param("electrum", character.coins().electrum())
        .param("gold", character.coins().gold())
        .param("platinum", character.coins().platinum())
        .update();
    UUID id = character.id();
    scores.forEach(
        (ability, value) ->
            jdbc.sql(
                    """
            INSERT INTO pc_ability VALUES (?, ?, ?)
            """)
                .params(id, ability.name(), value)
                .update());
    jdbc.sql("INSERT INTO pc_class(player_character_id,class_key,level) VALUES (?, ?, 1)")
        .params(id, classKey)
        .update();
    addLevel(id, classKey, 1, 1, hitDie);
    jdbc.sql("INSERT INTO pc_hit_dice(player_character_id,die_size) VALUES (?, ?)")
        .params(id, hitDie)
        .update();
    addProficiencies(id, proficiencies);
    inventory.forEach(
        item ->
            jdbc.sql(
                    """
                INSERT INTO inventory_item(id,player_character_id,item_key,quantity) VALUES (?, ?, ?, ?)
                """)
                .params(item.id(), id, item.key(), item.quantity())
                .update());
    addResources(id, resources);
  }

  public void fightingStyle(UUID id, String key) {
    jdbc.sql("UPDATE player_character SET fighting_style_key = ? WHERE id = ?")
        .params(key, id)
        .update();
  }

  public void addProficiencies(UUID id, List<Proficiency> proficiencies) {
    for (var proficiency : proficiencies)
      jdbc.sql(
              """
              INSERT INTO pc_proficiency VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
              """)
          .params(id, proficiency.kind(), proficiency.key(), proficiency.source())
          .update();
  }

  public Optional<Rolled> rolled(UUID campaign, UUID actor) {
    return jdbc.sql(
            "SELECT method, values_json::text FROM rolled_set WHERE campaign_id = ? AND user_id = ?")
        .params(campaign, actor)
        .query(
            (row, index) ->
                new Rolled(
                    AbilityGeneration.valueOf(row.getString(1)),
                    json.readValue(row.getString(2), new TypeReference<List<Integer>>() {})))
        .optional();
  }

  public void rememberRoll(
      UUID campaign, UUID actor, AbilityGeneration method, List<Integer> values) {
    jdbc.sql("INSERT INTO rolled_set VALUES (?, ?, ?, CAST(? AS JSONB))")
        .params(campaign, actor, method.name(), json.writeValueAsString(values))
        .update();
  }

  public void consumeRoll(UUID campaign, UUID actor) {
    jdbc.sql("DELETE FROM rolled_set WHERE campaign_id = ? AND user_id = ?")
        .params(campaign, actor)
        .update();
  }

  public Optional<String> grantFor(UUID character) {
    return jdbc.sql("SELECT class_key FROM pc_level_grant WHERE player_character_id = ?")
        .param(character)
        .query(String.class)
        .optional();
  }

  public void grant(UUID character, String classKey, UUID dm) {
    jdbc.sql(
            """
            INSERT INTO pc_level_grant(player_character_id,class_key,granted_by) VALUES (?, ?, ?)
            ON CONFLICT (player_character_id) DO NOTHING
            """)
        .params(character, classKey, dm)
        .update();
  }

  public void advance(
      UUID id,
      ClassLevel level,
      int totalLevel,
      int raw,
      int hp,
      Map<Ability, Integer> improvements,
      String feat,
      List<String> resources) {
    jdbc.sql(
            """
            UPDATE pc_class SET level = :level, subclass_key = :subclass
            WHERE player_character_id = :id AND class_key = :class
            """)
        .param("level", level.level())
        .param("subclass", level.subclass())
        .param("id", id)
        .param("class", level.key())
        .update();
    addLevel(id, level.key(), level.level(), totalLevel, raw);
    if (!improvements.isEmpty() || feat != null)
      jdbc.sql(
              """
              INSERT INTO pc_asi(player_character_id,class_key,class_level,increases,feat_key)
              VALUES (:id,:class,:level,CAST(:increases AS JSONB),:feat)
              """)
          .param("id", id)
          .param("class", level.key())
          .param("level", level.level())
          .param("increases", json.writeValueAsString(improvements))
          .param("feat", feat)
          .update();
    addResources(id, resources);
    jdbc.sql("UPDATE player_character SET hp_current = ? WHERE id = ?").params(hp, id).update();
    jdbc.sql("DELETE FROM pc_level_grant WHERE player_character_id = ?").param(id).update();
  }

  public void rename(UUID id, String name) {
    jdbc.sql("UPDATE player_character SET name = ? WHERE id = ?").params(name, id).update();
  }

  public Long lastLongRest(UUID id) {
    return jdbc.sql("SELECT last_long_rest_end_seconds FROM player_character WHERE id = ?")
        .param(id)
        .query(Long.class)
        .optional()
        .orElse(null);
  }

  public void lastLongRest(UUID id, long seconds) {
    jdbc.sql("UPDATE player_character SET last_long_rest_end_seconds = ? WHERE id = ?")
        .params(seconds, id)
        .update();
  }

  public void spentHitDice(UUID id, int size, int spent) {
    jdbc.sql(
            """
            INSERT INTO pc_hit_dice (player_character_id, die_size, spent) VALUES (?, ?, ?)
            ON CONFLICT (player_character_id, die_size) DO UPDATE SET spent = EXCLUDED.spent
            """)
        .params(id, size, spent)
        .update();
  }

  /**
   * Clears the death saves above 0 hit points, or three old failures would kill at the next fall to
   * 0.
   */
  public void hitPoints(UUID id, int current, int temporary) {
    jdbc.sql(
            """
            UPDATE player_character SET hp_current = ?, hp_temp = ?,
              death_successes = CASE WHEN ? > 0 THEN 0 ELSE death_successes END,
              death_failures = CASE WHEN ? > 0 THEN 0 ELSE death_failures END,
              stable_recovery_at = CASE WHEN ? > 0 THEN NULL ELSE stable_recovery_at END
            WHERE id = ?
            """)
        .params(current, temporary, current, current, current, id)
        .update();
  }

  public CombatMetadata combatMetadata(UUID id) {
    return jdbc.sql(
            """
            SELECT p.owner_id, p.death_successes, p.death_failures, p.stable_recovery_at,
                p.exhaustion, p.condition_effects::text, g.game_seconds, p.bardic_inspiration::text,
                p.stable_recovery_order
            FROM player_character p JOIN game_clock g ON g.campaign_id = p.campaign_id WHERE p.id = ?
            """)
        .param(id)
        .query(
            (row, index) ->
                new CombatMetadata(
                    row.getObject(1, UUID.class),
                    row.getInt(2),
                    row.getInt(3),
                    row.getObject(4, Long.class),
                    row.getInt(5),
                    json.readValue(
                        row.getString(6), new TypeReference<List<ConditionInstance>>() {}),
                    row.getLong(7),
                    row.getString(8) == null
                        ? null
                        : json.readValue(row.getString(8), BardicInspiration.class),
                    row.getLong(9)))
        .single();
  }

  public void setConditionEffects(UUID id, List<ConditionInstance> effects) {
    jdbc.sql("UPDATE player_character SET condition_effects=CAST(? AS jsonb) WHERE id=?")
        .params(json.writeValueAsString(effects), id)
        .update();
  }

  public void combatVitals(
      UUID id,
      int hp,
      int temporary,
      int successes,
      int failures,
      Long recoveryAt,
      int exhaustion,
      List<ConditionInstance> effects,
      BardicInspiration inspiration,
      long recoveryOrder) {
    jdbc.sql(
            """
            UPDATE player_character SET hp_current=?, hp_temp=?, death_successes=?, death_failures=?,
              stable_recovery_at=?, exhaustion=?, condition_effects=CAST(? AS jsonb),
              bardic_inspiration=CAST(? AS jsonb), stable_recovery_order=? WHERE id=?
            """)
        .params(
            hp,
            temporary,
            successes,
            failures,
            recoveryAt,
            exhaustion,
            json.writeValueAsString(effects),
            inspiration == null ? null : json.writeValueAsString(inspiration),
            recoveryOrder,
            id)
        .update();
  }

  public List<Item> inventory(UUID id) {
    return jdbc.sql(
            """
            SELECT id, item_key, quantity, equipment_slot, identified, silvered, corrosion,
                   charges, attuned_to, lit, container_id, slot_override_note,
                   light_ends_at, light_remaining_seconds, light_facing, light_hooded
            FROM inventory_item
            WHERE player_character_id = ? ORDER BY item_key, id
            """)
        .param(id)
        .query((row, index) -> readItem(row))
        .list();
  }

  private static Item readItem(ResultSet row) throws SQLException {
    return new Item(
        row.getObject(1, UUID.class),
        row.getString(2),
        row.getInt(3),
        row.getString(4),
        row.getBoolean(5),
        row.getBoolean(6),
        row.getInt(7),
        row.getObject(8) == null ? null : Integer.valueOf(row.getInt(8)),
        row.getObject(9, UUID.class),
        row.getBoolean(10),
        row.getObject(11, UUID.class),
        row.getString(12),
        readLight(row));
  }

  private static ItemLight readLight(ResultSet row) throws SQLException {
    Long deadline = row.getObject("light_ends_at", Long.class);
    Long remaining = row.getObject("light_remaining_seconds", Long.class);
    if (deadline == null && remaining == null) return null;
    String facing = row.getString("light_facing");
    return new ItemLight(
        deadline,
        remaining == null ? 0 : remaining,
        facing == null ? null : Facing.valueOf(facing),
        row.getBoolean("light_hooded"));
  }

  public record GroundItem(Item item, Cell position) {}

  public List<GroundItem> mappedGroundItems(UUID encounter) {
    return jdbc.sql(
            """
            SELECT id, item_key, quantity, equipment_slot, identified, silvered, corrosion,
                   charges, attuned_to, lit, container_id, slot_override_note,
                   light_ends_at, light_remaining_seconds, light_facing, light_hooded, ground_x, ground_y
            FROM inventory_item
            WHERE ground_encounter_id = ? AND ground_x IS NOT NULL AND ground_y IS NOT NULL
            ORDER BY item_key, id
            """)
        .param(encounter)
        .query(
            (row, index) ->
                new GroundItem(
                    readItem(row), new Cell(row.getInt("ground_x"), row.getInt("ground_y"))))
        .list();
  }

  public boolean dropOnMap(UUID character, UUID item, UUID encounter, Cell square) {
    int moved =
        jdbc.sql(
                """
            UPDATE inventory_item
            SET player_character_id = NULL, ground_encounter_id = ?, ground_x = ?, ground_y = ?,
                equipment_slot = NULL, slot_override_note = NULL, lit = false, container_id = NULL
            WHERE id = ? AND player_character_id = ?
            """)
            .params(encounter, square.column(), square.row(), item, character)
            .update();
    if (moved == 0) return false;
    jdbc.sql(
            "UPDATE inventory_item SET container_id = NULL WHERE container_id = ? AND player_character_id = ?")
        .params(item, character)
        .update();
    return true;
  }

  public boolean pickUpFromMap(UUID encounter, UUID item, UUID character) {
    return jdbc.sql(
                """
            UPDATE inventory_item
            SET player_character_id = ?, ground_encounter_id = NULL, ground_x = NULL, ground_y = NULL
            WHERE id = ? AND ground_encounter_id = ?
              AND ground_x IS NOT NULL AND ground_y IS NOT NULL
            """)
            .params(character, item, encounter)
            .update()
        == 1;
  }

  public void inventoryQuantity(UUID character, Item entry, int quantity) {
    if (quantity == 0) {
      jdbc.sql("DELETE FROM inventory_item WHERE id = ? AND player_character_id = ?")
          .params(entry.id(), character)
          .update();
      return;
    }
    jdbc.sql(
            """
        INSERT INTO inventory_item (id, player_character_id, item_key, quantity)
        VALUES (?, ?, ?, ?)
        ON CONFLICT (id) DO UPDATE SET quantity = EXCLUDED.quantity
        WHERE inventory_item.player_character_id = EXCLUDED.player_character_id
        """)
        .params(entry.id(), character, entry.key(), quantity)
        .update();
  }

  public void saveInventoryItem(UUID character, Item item) {
    jdbc.sql(
            """
        INSERT INTO inventory_item (
          id, player_character_id, item_key, quantity, equipment_slot,
          identified, silvered, corrosion, charges, attuned_to, lit, container_id, slot_override_note,
          light_ends_at, light_remaining_seconds, light_facing, light_hooded)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (id) DO UPDATE SET quantity = EXCLUDED.quantity, charges = EXCLUDED.charges,
            equipment_slot = EXCLUDED.equipment_slot, lit = EXCLUDED.lit, container_id = EXCLUDED.container_id,
            slot_override_note = EXCLUDED.slot_override_note,
            attuned_to = EXCLUDED.attuned_to, identified = EXCLUDED.identified,
            silvered = EXCLUDED.silvered, corrosion = EXCLUDED.corrosion,
            light_ends_at = EXCLUDED.light_ends_at, light_remaining_seconds = EXCLUDED.light_remaining_seconds,
            light_facing = EXCLUDED.light_facing, light_hooded = EXCLUDED.light_hooded
        WHERE inventory_item.player_character_id = EXCLUDED.player_character_id
        """)
        .params(
            item.id(),
            character,
            item.key(),
            item.quantity(),
            item.slot(),
            item.identified(),
            item.silvered(),
            item.corrosion(),
            item.charges(),
            item.attunedTo(),
            item.lit(),
            item.container(),
            item.slotOverrideNote(),
            lightEndsAt(item.light()),
            lightRemaining(item.light()),
            lightFacing(item.light()),
            item.light() != null && item.light().hooded())
        .update();
  }

  private static Long lightEndsAt(ItemLight light) {
    return light == null ? null : light.endsAt();
  }

  private static Long lightRemaining(ItemLight light) {
    return light == null || light.endsAt() != null ? null : light.fuelSeconds();
  }

  private static String lightFacing(ItemLight light) {
    return light == null || light.facing() == null ? null : light.facing().name();
  }

  public boolean groundItemLight(UUID encounter, UUID item, ItemLight light) {
    return jdbc.sql(
                """
        UPDATE inventory_item SET light_ends_at = ?, light_remaining_seconds = ?,
          light_facing = ?, light_hooded = ?, quantity = 1
        WHERE id = ? AND ground_encounter_id = ? AND ground_x IS NOT NULL AND ground_y IS NOT NULL
        """)
            .params(
                lightEndsAt(light),
                lightRemaining(light),
                lightFacing(light),
                light.hooded(),
                item,
                encounter)
            .update()
        == 1;
  }

  public void groundItem(UUID encounter, UUID id, Item item, Cell square) {
    jdbc.sql(
            """
            INSERT INTO inventory_item (
              id, ground_encounter_id, item_key, quantity, identified, silvered, corrosion, charges, attuned_to, ground_x, ground_y,
              light_ends_at, light_remaining_seconds, light_facing, light_hooded)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .params(
            id,
            encounter,
            item.key(),
            item.quantity(),
            item.identified(),
            item.silvered(),
            item.corrosion(),
            item.charges(),
            item.attunedTo(),
            square == null ? null : square.column(),
            square == null ? null : square.row(),
            lightEndsAt(item.light()),
            lightRemaining(item.light()),
            lightFacing(item.light()),
            item.light() != null && item.light().hooded())
        .update();
  }

  public void groundCorrosion(UUID encounter, UUID item, int corrosion) {
    jdbc.sql("UPDATE inventory_item SET corrosion = ? WHERE id = ? AND ground_encounter_id = ?")
        .params(corrosion, item, encounter)
        .update();
  }

  public boolean removeGroundItem(UUID encounter, UUID item) {
    return jdbc.sql("DELETE FROM inventory_item WHERE id = ? AND ground_encounter_id = ?")
            .params(item, encounter)
            .update()
        == 1;
  }

  public boolean restoreAmmunition(UUID character, UUID item, String key, int quantity) {
    return jdbc.sql(
                """
        INSERT INTO inventory_item (id, player_character_id, item_key, quantity)
        VALUES (?, ?, ?, ?)
        ON CONFLICT (id) DO UPDATE SET quantity = inventory_item.quantity + EXCLUDED.quantity
        WHERE inventory_item.player_character_id = EXCLUDED.player_character_id
          AND inventory_item.item_key = EXCLUDED.item_key
        """)
            .params(item, character, key, quantity)
            .update()
        == 1;
  }

  public Map<UUID, String> equippedSlots(UUID id) {
    var slots = new java.util.HashMap<UUID, String>();
    jdbc.sql(
            """
            SELECT id, equipment_slot FROM inventory_item
            WHERE player_character_id = ? AND equipment_slot IS NOT NULL
            """)
        .param(id)
        .query((row, index) -> Map.entry(row.getObject(1, UUID.class), row.getString(2)))
        .list()
        .forEach(entry -> slots.put(entry.getKey(), entry.getValue()));
    return Map.copyOf(slots);
  }

  public void dropHeld(UUID id) {
    jdbc.sql(
            """
            UPDATE inventory_item SET equipment_slot = NULL
            WHERE player_character_id = ? AND equipment_slot IN ('MAIN_HAND', 'OFF_HAND', 'BOTH_HANDS')
            """)
        .param(id)
        .update();
  }

  public boolean inActiveEncounter(UUID id) {
    return jdbc.sql(
            """
            SELECT EXISTS (SELECT 1 FROM combatant c JOIN encounter e ON e.id = c.encounter_id
              WHERE c.character_id = ? AND e.state IN ('INITIATIVE', 'ACTIVE')
                AND (c.tactics->>'firstRound')::bigint <> ?)
            """)
        .params(id, Integer.MAX_VALUE)
        .query(Boolean.class)
        .single();
  }

  public record CombatMetadata(
      UUID owner,
      int successes,
      int failures,
      Long recoveryAt,
      int exhaustion,
      List<ConditionInstance> effects,
      long gameSeconds,
      BardicInspiration inspiration,
      long recoveryOrder) {}

  public void equip(UUID id, Map<UUID, String> slots) {
    var overrides = new java.util.HashMap<UUID, String>();
    for (var item : inventory(id)) {
      if (item.slotOverrideNote() != null && item.slot().equals(slots.get(item.id())))
        overrides.put(item.id(), item.slotOverrideNote());
    }
    equip(id, slots, overrides);
  }

  public void equip(UUID id, Map<UUID, String> slots, Map<UUID, String> overrides) {
    jdbc.sql(
            "UPDATE inventory_item SET equipment_slot = NULL, slot_override_note = NULL WHERE player_character_id = ?")
        .param(id)
        .update();
    slots.forEach(
        (item, slot) ->
            jdbc.sql(
                    """
            UPDATE inventory_item SET equipment_slot = ?, slot_override_note = ?
            WHERE id = ? AND player_character_id = ?
            """)
                .params(slot, overrides.get(item), item, id)
                .update());
    jdbc.sql(
            "UPDATE inventory_item SET lit = FALSE WHERE player_character_id = ? AND equipment_slot IS NULL AND lit")
        .param(id)
        .update();
  }

  public void updateAbilities(UUID id, Map<Ability, Integer> scores) {
    scores.forEach(
        (ability, score) ->
            jdbc.sql(
                    """
            UPDATE pc_ability SET score = ? WHERE player_character_id = ? AND ability = ?
            """)
                .params(score, id, ability.name())
                .update());
  }

  public void condition(UUID id, String key, boolean add) {
    String statement =
        add
            ? "INSERT INTO pc_condition VALUES (?, ?) ON CONFLICT DO NOTHING"
            : "DELETE FROM pc_condition WHERE player_character_id = ? AND condition_key = ?";
    jdbc.sql(statement).params(id, key).update();
  }

  public boolean alwaysPassReaction(UUID id, String feature) {
    return jdbc.sql(
            """
            SELECT EXISTS(SELECT 1 FROM character_reaction_preference WHERE character_id = ? AND feature_key = ?)
            """)
        .params(id, feature)
        .query(Boolean.class)
        .single();
  }

  public void setBardicInspiration(UUID id, BardicInspiration inspiration) {
    jdbc.sql("UPDATE player_character SET bardic_inspiration = CAST(? AS jsonb) WHERE id = ?")
        .param(inspiration == null ? null : json.writeValueAsString(inspiration))
        .param(id)
        .update();
  }

  public Map<Integer, Integer> spentSlots(UUID id) {
    var slots = new java.util.TreeMap<Integer, Integer>();
    jdbc.sql("SELECT slot_level, used FROM pc_slot WHERE player_character_id = ? AND used > 0")
        .param(id)
        .query((row, index) -> Map.entry(row.getInt(1), row.getInt(2)))
        .list()
        .forEach(slot -> slots.put(slot.getKey(), slot.getValue()));
    return Map.copyOf(slots);
  }

  public void spellSlot(UUID id, int level, int used) {
    jdbc.sql(
            """
            INSERT INTO pc_slot (player_character_id, slot_level, used) VALUES (?, ?, ?)
            ON CONFLICT (player_character_id, slot_level) DO UPDATE SET used = EXCLUDED.used
            """)
        .params(id, level, used)
        .update();
  }

  public void resource(UUID id, String key, int used) {
    jdbc.sql("UPDATE pc_resource SET used = ? WHERE player_character_id = ? AND resource_key = ?")
        .params(used, id, key)
        .update();
  }

  private void addLevel(UUID id, String key, int classLevel, int totalLevel, int raw) {
    jdbc.sql("INSERT INTO pc_class_level VALUES (?, ?, ?, ?, ?)")
        .params(id, key, classLevel, totalLevel, raw)
        .update();
  }

  private void addResources(UUID id, List<String> resources) {
    for (String resource : resources)
      jdbc.sql(
              """
              INSERT INTO pc_resource(player_character_id,resource_key) VALUES (?, ?) ON CONFLICT DO NOTHING
              """)
          .params(id, resource)
          .update();
  }

  /** The coins a character holds, by denomination. */
  public Coins coins(UUID id) {
    return jdbc.sql(
            """
            SELECT copper, silver, electrum, gold, platinum FROM player_character WHERE id = ?
            """)
        .param(id)
        .query((row, index) -> readCoins(row))
        .single();
  }

  public void saveCoins(UUID id, Coins coins) {
    jdbc.sql(
            """
            UPDATE player_character
            SET copper = ?, silver = ?, electrum = ?, gold = ?, platinum = ?
            WHERE id = ?
            """)
        .params(
            coins.copper(), coins.silver(), coins.electrum(), coins.gold(), coins.platinum(), id)
        .update();
  }

  public void setAttunedTo(UUID item, UUID character) {
    jdbc.sql("UPDATE inventory_item SET attuned_to = ? WHERE id = ?")
        .params(character, item)
        .update();
  }

  public void endAttunements(UUID character) {
    jdbc.sql("UPDATE inventory_item SET attuned_to = NULL, lit = FALSE WHERE attuned_to = ?")
        .param(character)
        .update();
  }

  public boolean hasUnidentifiedItem(UUID campaign, UUID item) {
    return jdbc.sql(
            """
            SELECT EXISTS (
              SELECT 1 FROM inventory_item i JOIN player_character pc ON pc.id = i.player_character_id
              WHERE pc.campaign_id = ? AND i.id = ? AND NOT i.identified)
            """)
        .params(campaign, item)
        .query(Boolean.class)
        .single();
  }

  public void setIdentified(UUID item, boolean identified) {
    jdbc.sql("UPDATE inventory_item SET identified = ? WHERE id = ?")
        .params(identified, item)
        .update();
  }

  public boolean changeCharges(UUID character, UUID item, int expected, int charges) {
    return jdbc.sql(
                "UPDATE inventory_item SET charges = ? WHERE id = ? AND player_character_id = ? AND charges = ?")
            .params(charges, item, character, expected)
            .update()
        == 1;
  }

  private static Header header(ResultSet row, int index) throws SQLException {
    return new Header(
        row.getObject("id", UUID.class),
        row.getObject("campaign_id", UUID.class),
        row.getObject("owner_id", UUID.class),
        row.getString("name"),
        row.getString("species_key"),
        row.getString("background_key"),
        row.getString("fighting_style_key"),
        row.getInt("hp_current"),
        row.getInt("hp_temp"),
        readCoins(row),
        row.getLong("xp"),
        row.getString("portrait_asset_id"));
  }

  private static Coins readCoins(ResultSet row) throws SQLException {
    return new Coins(
        row.getInt("copper"),
        row.getInt("silver"),
        row.getInt("electrum"),
        row.getInt("gold"),
        row.getInt("platinum"));
  }

  public record Header(
      UUID id,
      UUID campaign,
      UUID owner,
      String name,
      String species,
      String background,
      String style,
      int hp,
      int temporaryHp,
      Coins coins,
      long xp,
      String portraitAssetId) {}

  /** Coins by denomination. */
  public record Coins(int copper, int silver, int electrum, int gold, int platinum) {
    public Coins {
      if (copper < 0 || silver < 0 || electrum < 0 || gold < 0 || platinum < 0) {
        throw new IllegalArgumentException("A coin count cannot be negative");
      }
    }

    /**
     * A starting purse: gold, silver and copper, so that no one starts with thousands of copper.
     */
    public static Coins fromCopper(long total) {
      if (total < 0) throw new IllegalArgumentException("A purse cannot be negative");
      return new Coins(
          Math.toIntExact(total % 10),
          Math.toIntExact(total % 100 / 10),
          0,
          Math.toIntExact(total / 100),
          0);
    }

    public long totalCopper() {
      return copper + silver * 10L + electrum * 50L + gold * 100L + platinum * 1000L;
    }
  }

  public record ClassLevel(String key, String subclass, int level) {}

  public record Proficiency(String kind, String key, String source) {}

  public record Item(
      UUID id,
      String key,
      int quantity,
      String slot,
      boolean identified,
      boolean silvered,
      int corrosion,
      Integer charges,
      UUID attunedTo,
      boolean lit,
      UUID container,
      String slotOverrideNote,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          ItemLight light) {
    public Item(UUID id, String key, int quantity, String slot) {
      this(id, key, quantity, slot, true, false, 0, null, null, false, null, null, null);
    }

    public Item splitRemainder(UUID newId) {
      return new Item(
          newId,
          key,
          quantity - 1,
          null,
          identified,
          silvered,
          corrosion,
          null,
          null,
          false,
          container,
          null,
          null);
    }

    public Item light(ItemLight next) {
      return new Item(
          id,
          key,
          quantity,
          slot,
          identified,
          silvered,
          corrosion,
          charges,
          attunedTo,
          lit,
          container,
          slotOverrideNote,
          next);
    }

    public Item corrosion(int next) {
      return new Item(
          id,
          key,
          quantity,
          slot,
          identified,
          silvered,
          next,
          charges,
          attunedTo,
          lit,
          container,
          slotOverrideNote,
          light);
    }

    public Item quantity(int count) {
      return new Item(
          id,
          key,
          count,
          slot,
          identified,
          silvered,
          corrosion,
          charges,
          attunedTo,
          lit,
          container,
          slotOverrideNote,
          light);
    }

    public Item charges(int count) {
      return new Item(
          id,
          key,
          quantity,
          slot,
          identified,
          silvered,
          corrosion,
          count,
          attunedTo,
          lit,
          container,
          slotOverrideNote,
          light);
    }

    public Item equipped(String position, String overrideNote) {
      return new Item(
          id,
          key,
          quantity,
          position,
          identified,
          silvered,
          corrosion,
          charges,
          attunedTo,
          lit && position != null,
          container,
          overrideNote,
          light);
    }

    public Item identifiedItem() {
      return new Item(
          id,
          key,
          quantity,
          slot,
          true,
          silvered,
          corrosion,
          charges,
          attunedTo,
          lit,
          container,
          slotOverrideNote,
          light);
    }

    public Item lit(boolean active) {
      return new Item(
          id,
          key,
          quantity,
          slot,
          identified,
          silvered,
          corrosion,
          charges,
          attunedTo,
          active,
          container,
          slotOverrideNote,
          light);
    }

    public Item storedIn(UUID bag) {
      return new Item(
          id,
          key,
          quantity,
          null,
          identified,
          silvered,
          corrosion,
          charges,
          attunedTo,
          false,
          bag,
          null,
          light);
    }
  }

  public record Resource(String key, int used) {}

  public record Rolled(AbilityGeneration method, List<Integer> values) {}

  public record SpentHitDice(int size, int spent) {}

  public record State(
      Header header,
      Map<Ability, Integer> base,
      Map<Ability, Integer> improvements,
      List<ClassLevel> classes,
      List<Integer> rawHealth,
      List<SpentHitDice> spentHitDice,
      List<Proficiency> proficiencies,
      List<Item> inventory,
      List<Resource> resources,
      List<String> conditions,
      List<String> feats,
      String grantedClass,
      CombatMetadata combat) {}
}
