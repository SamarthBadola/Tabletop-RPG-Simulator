package com.github.sbadolankaur.rpg.campaign.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@Repository
class CheckpointState {
  private static final int SCHEMA_VERSION = 1;
  private static final String CHARACTERS =
      "SELECT id FROM player_character WHERE campaign_id = :campaign";
  private static final String ENCOUNTERS = "SELECT id FROM encounter WHERE campaign_id = :campaign";
  private static final String SCENES = "SELECT id FROM scene WHERE campaign_id = :campaign";
  private static final String MAPS = "SELECT id FROM battle_map WHERE campaign_id = :campaign";
  private static final List<Table> TABLES = tables();
  private static final String READ =
      TABLES.stream()
          .map(
              table ->
                  "SELECT '%s' AS name, COALESCE(jsonb_agg(to_jsonb(t)), '[]'::jsonb) AS rows FROM %s t WHERE %s"
                      .formatted(table.name(), table.name(), table.scope()))
          .collect(Collectors.joining(" UNION ALL "));

  private final JdbcClient jdbc;
  private final JsonMapper json;

  CheckpointState(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  String capture(UUID campaign, long gameSeconds) {
    return jdbc.sql(
            """
        SELECT jsonb_build_object(
          'schemaVersion', :schemaVersion, 'gameSeconds', :seconds, 'settingsMode', c.settings_mode,
          'tables', (SELECT jsonb_object_agg(name, rows) FROM (%s) AS campaign_rows)
        )::text FROM campaign c WHERE c.id = :campaign
        """
                .formatted(READ))
        .param("schemaVersion", SCHEMA_VERSION)
        .param("seconds", gameSeconds)
        .param("campaign", campaign)
        .query(String.class)
        .single();
  }

  boolean hasArchiveTables(JsonNode rows) {
    return rows.isObject()
        && rows.size() == TABLES.size()
        && TABLES.stream()
            .allMatch(
                table -> {
                  var data = rows.path(table.name());
                  if (!data.isArray()) return false;
                  for (JsonNode row : data) if (!row.isObject()) return false;
                  return true;
                });
  }

  long restore(UUID campaign, String snapshot) {
    JsonNode state = json.readTree(snapshot);
    if (state.path("schemaVersion").asInt() != SCHEMA_VERSION)
      throw new IllegalStateException("Unsupported checkpoint schema");
    var rows = state.path("tables");
    long prior = versionFloor(campaign);
    preserveOwners(campaign, (ArrayNode) rows.path("player_character"));
    for (Table table : TABLES.reversed()) {
      if (table.name().equals("asset")) continue;
      jdbc.sql("DELETE FROM " + table.name() + " WHERE " + table.scope())
          .param("campaign", campaign)
          .update();
    }
    for (Table table : TABLES) {
      var members = rows.path(table.name());
      if (members.isEmpty()) continue;
      if (table.name().equals("game_session")) {
        // The last scene is restored once both sides of the session/scene relationship exist.
        members = members.deepCopy();
        for (var row : members) ((ObjectNode) row).putNull("last_scene_id");
      }
      String duplicates = table.name().equals("asset") ? " ON CONFLICT DO NOTHING" : "";
      jdbc.sql(
              "INSERT INTO %s OVERRIDING SYSTEM VALUE SELECT * FROM ".formatted(table.name())
                  + "jsonb_populate_recordset(NULL::"
                  + table.name()
                  + ", CAST(:rows AS jsonb))"
                  + duplicates)
          .param("rows", members.toString())
          .update();
    }
    jdbc.sql(
            """
        UPDATE game_session g SET last_scene_id = p.last_scene_id
        FROM jsonb_populate_recordset(NULL::game_session, CAST(:rows AS jsonb)) p
        WHERE g.campaign_id = :campaign AND g.id = p.id
        """)
        .param("campaign", campaign)
        .param("rows", rows.path("game_session").toString())
        .update();
    jdbc.sql("UPDATE campaign SET settings_mode = ? WHERE id = ?")
        .params(state.path("settingsMode").asString(), campaign)
        .update();
    setVersions(campaign, Math.incrementExact(Math.max(prior, versionFloor(campaign))));
    return state.path("gameSeconds").asLong();
  }

  private void preserveOwners(UUID campaign, ArrayNode characters) {
    var owners =
        jdbc
            .sql(
                "SELECT id, owner_id, held_owner_username FROM player_character WHERE campaign_id = ?")
            .param(campaign)
            .query(
                (row, index) ->
                    java.util.Map.entry(
                        row.getObject(1, UUID.class),
                        new Ownership(row.getObject(2, UUID.class), row.getString(3))))
            .list()
            .stream()
            .collect(Collectors.toMap(java.util.Map.Entry::getKey, java.util.Map.Entry::getValue));
    var members =
        jdbc
            .sql("SELECT user_id, role FROM campaign_member WHERE campaign_id = ?")
            .param(campaign)
            .query(
                (row, index) -> java.util.Map.entry(row.getObject(1, UUID.class), row.getString(2)))
            .list()
            .stream()
            .collect(Collectors.toMap(java.util.Map.Entry::getKey, java.util.Map.Entry::getValue));
    UUID dm =
        members.entrySet().stream()
            .filter(member -> "DM".equals(member.getValue()))
            .map(java.util.Map.Entry::getKey)
            .findFirst()
            .orElseThrow();
    for (var row : characters) {
      UUID id = UUID.fromString(row.path("id").asString());
      UUID saved = UUID.fromString(row.path("owner_id").asString());
      String savedHold = row.path("held_owner_username").asString(null);
      Ownership ownership = owners.getOrDefault(id, new Ownership(saved, savedHold));
      UUID owner = ownership.owner();
      ((ObjectNode) row).put("owner_id", (members.containsKey(owner) ? owner : dm).toString());
      ((ObjectNode) row).put("held_owner_username", ownership.heldName());
    }
  }

  private long versionFloor(UUID campaign) {
    return jdbc.sql(
            """
        SELECT GREATEST(restore_version_floor,
          (SELECT MAX(version) FROM encounter WHERE campaign_id = :campaign),
          (SELECT MAX(version) FROM pending_reaction WHERE campaign_id = :campaign),
          (SELECT MAX(version) FROM battle_map WHERE campaign_id = :campaign),
          (SELECT MAX(light_version) FROM scene WHERE campaign_id = :campaign),
          (SELECT MAX(revision) FROM campaign_ambience WHERE campaign_id = :campaign))
        FROM game_clock WHERE campaign_id = :campaign
        """)
        .param("campaign", campaign)
        .query(Long.class)
        .single();
  }

  private void setVersions(UUID campaign, long version) {
    for (String table : List.of("encounter", "pending_reaction", "battle_map"))
      jdbc.sql("UPDATE " + table + " SET version = ? WHERE campaign_id = ?")
          .params(version, campaign)
          .update();
    jdbc.sql("UPDATE scene SET light_version = ? WHERE campaign_id = ?")
        .params(version, campaign)
        .update();
    jdbc.sql(
            """
        INSERT INTO campaign_ambience (campaign_id, revision) VALUES (?, ?)
        ON CONFLICT (campaign_id) DO UPDATE SET revision = EXCLUDED.revision
        """)
        .params(campaign, version)
        .update();
    jdbc.sql("UPDATE game_clock SET restore_version_floor = ? WHERE campaign_id = ?")
        .params(version, campaign)
        .update();
  }

  private static List<Table> tables() {
    var order = new ArrayList<Table>();
    direct(
        order,
        "asset",
        "campaign_pack",
        "campaign_setting",
        "campaign_setting_default_once",
        "campaign_action",
        "campaign_event",
        "campaign_sound",
        "campaign_ambience",
        "game_session",
        "battle_map");
    order.add(new Table("map_cell", "map_id IN (" + MAPS + ")"));
    direct(order, "scene", "player_character");
    indirect(
        order,
        "player_character_id",
        CHARACTERS,
        "pc_ability",
        "pc_class",
        "pc_class_level",
        "pc_asi",
        "pc_hit_dice",
        "pc_proficiency",
        "pc_resource",
        "pc_condition",
        "pc_slot",
        "pc_spell",
        "pc_level_grant");
    indirect(order, "character_id", CHARACTERS, "character_reaction_preference");
    indirect(order, "scene_id", SCENES, "scene_character_light_override", "hazard_instance");
    indirect(
        order,
        "hazard_instance_id",
        "SELECT id FROM hazard_instance WHERE scene_id IN (" + SCENES + ")",
        "hazard_trigger_log");
    direct(order, "encounter", "map_trigger");
    indirect(order, "map_id", MAPS, "map_trigger_cell");
    indirect(order, "encounter_id", ENCOUNTERS, "map_trigger_use");
    indirect(
        order,
        "encounter_id",
        ENCOUNTERS,
        "combatant",
        "encounter_action",
        "combat_event",
        "fall_event");
    order.add(
        new Table(
            "affliction",
            "character_id IN ("
                + CHARACTERS
                + ") OR combatant_id IN (SELECT id FROM combatant WHERE encounter_id IN ("
                + ENCOUNTERS
                + "))"));
    order.add(
        new Table(
            "inventory_item",
            "player_character_id IN ("
                + CHARACTERS
                + ") OR ground_scene_id IN ("
                + SCENES
                + ") OR ground_encounter_id IN ("
                + ENCOUNTERS
                + ")"));
    direct(
        order,
        "queued_creature",
        "pending_reaction",
        "spell_light",
        "rolled_set",
        "monster_image",
        "journal_entry",
        "journal_candidate_review",
        "story_reminder",
        "handout",
        "live_rest_plan",
        "player_rest_result");
    return List.copyOf(order);
  }

  private static void direct(List<Table> tables, String... names) {
    for (String name : names) tables.add(new Table(name, "campaign_id = :campaign"));
  }

  private static void indirect(List<Table> tables, String column, String query, String... names) {
    for (String name : names) tables.add(new Table(name, column + " IN (" + query + ")"));
  }

  private record Ownership(UUID owner, String heldName) {}

  private record Table(String name, String scope) {}
}
