package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.MonsterState;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Table;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Tactics;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.encounter.application.Encounters.Recap;
import com.github.sbadolankaur.rpg.engine.affliction.Breath;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class EncounterStore {
  private static final String TABLE_COLUMNS =
      "id,campaign_id,name,state,round,acting_id,budget::text,version,in_lair,map_id";
  private static final String EVENT_COLUMNS =
      """
      id,seq,game_time_seconds,round,type,audience,payload::text,
      (SELECT CASE WHEN undo.type IN ('CorrectionUndone','ActionUndone') THEN 'Undone' ELSE 'Corrected' END
       FROM combat_event undo WHERE undo.encounter_id = event.encounter_id AND undo.audience = 'DM'
       AND undo.type IN ('CorrectionApplied','CorrectionUndone','ActionUndone')
       AND undo.payload->>'entryId' = event.id::text ORDER BY undo.seq DESC LIMIT 1)
      """;
  private final JdbcClient jdbc;
  private final EncounterNotifier notifier;
  private final JsonMapper json;

  EncounterStore(JdbcClient jdbc, JsonMapper json, EncounterNotifier notifier) {
    this.jdbc = jdbc;
    this.notifier = notifier;
    this.json = json;
  }

  public List<Table> list(UUID campaign) {
    return jdbc.sql(
            "SELECT " + TABLE_COLUMNS + " FROM encounter WHERE campaign_id = ? ORDER BY id DESC")
        .param(campaign)
        .query(this::table)
        .list();
  }

  public Optional<Table> running(UUID campaign) {
    return jdbc.sql(
            "SELECT "
                + TABLE_COLUMNS
                + " FROM encounter WHERE campaign_id = ? AND state IN ('INITIATIVE', 'ACTIVE')")
        .param(campaign)
        .query(this::table)
        .optional();
  }

  public void bindCurrentPlace(UUID campaign, UUID encounter) {
    jdbc.sql(
            """
        UPDATE encounter SET scene_id = (
          SELECT id FROM scene WHERE campaign_id = :campaign AND active
        ) WHERE id = :encounter AND campaign_id = :campaign
        """)
        .param("campaign", campaign)
        .param("encounter", encounter)
        .update();
  }

  public void signalActivity(UUID campaign) {
    notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, "ALL", null);
  }

  public List<UUID> playerIds(UUID campaign) {
    return jdbc.sql("SELECT user_id FROM campaign_member WHERE campaign_id = ? AND role = 'PLAYER'")
        .param(campaign)
        .query(UUID.class)
        .list();
  }

  public void signalPlayerActivity(UUID encounter, UUID viewer) {
    notifier.changed(EncounterNotifier.Scope.ENCOUNTER, encounter, "PLAYERS", viewer);
  }

  public Optional<Table> find(UUID campaign, UUID encounter, boolean lock) {
    return jdbc.sql(
            "SELECT "
                + TABLE_COLUMNS
                + " FROM encounter WHERE campaign_id = ? AND id = ?"
                + (lock ? " FOR UPDATE" : ""))
        .params(campaign, encounter)
        .query(this::table)
        .optional();
  }

  public record AmmunitionStack(UUID character, UUID item, String key, int spent) {}

  public List<AmmunitionStack> expendedAmmunition(UUID campaign, UUID encounter) {
    return jdbc.sql(
            """
        SELECT s.character_id, s.item_id, s.item_key, s.spent - coalesce(d.destroyed, 0)
        FROM (
          SELECT a.payload->>'characterId' AS character_id, a.payload->>'itemId' AS item_id,
                 a.payload->>'itemKey' AS item_key, count(*) AS spent
          FROM combat_event a
          WHERE a.encounter_id = ? AND a.type = 'AmmunitionSpent'
            AND NOT EXISTS (
              SELECT 1 FROM combat_event u
              JOIN combat_event x ON x.id::text = u.payload->>'entryId'
              WHERE u.encounter_id = a.encounter_id AND u.type = 'ActionUndone'
                AND x.encounter_id = a.encounter_id AND x.action_id = a.action_id
            )
            AND NOT EXISTS (
              SELECT 1 FROM campaign_event e
              WHERE e.campaign_id = ? AND e.type = 'AmmunitionRecovered'
                AND e.payload->>'encounterId' = a.encounter_id::text
                AND e.payload->>'characterId' = a.payload->>'characterId'
                AND e.payload->>'itemId' = a.payload->>'itemId'
            )
          GROUP BY a.payload->>'characterId', a.payload->>'itemId', a.payload->>'itemKey'
        ) s
        LEFT JOIN (
          -- Metal ammunition that hit a rust monster is gone and cannot be recovered (RS-MON-026).
          SELECT x.payload->>'characterId' AS character_id, x.payload->>'itemId' AS item_id,
                 count(*) AS destroyed
          FROM combat_event x
          WHERE x.encounter_id = ? AND x.type = 'AmmunitionDestroyed'
            AND NOT EXISTS (
              SELECT 1 FROM combat_event u
              JOIN combat_event y ON y.id::text = u.payload->>'entryId'
              WHERE u.encounter_id = x.encounter_id AND u.type = 'ActionUndone'
                AND y.encounter_id = x.encounter_id AND y.action_id = x.action_id
            )
          GROUP BY x.payload->>'characterId', x.payload->>'itemId'
        ) d ON d.character_id = s.character_id AND d.item_id = s.item_id
        WHERE s.spent - coalesce(d.destroyed, 0) > 0
        ORDER BY s.character_id, s.item_id
        """)
        .params(encounter, campaign, encounter)
        .query(
            (row, index) ->
                new AmmunitionStack(
                    UUID.fromString(row.getString(1)), UUID.fromString(row.getString(2)),
                    row.getString(3), row.getInt(4)))
        .list();
  }

  public List<Event> lairEvents(UUID encounter, int sinceRound) {
    return jdbc.sql(
            "SELECT "
                + EVENT_COLUMNS
                + """
             FROM combat_event event
             WHERE event.encounter_id = ? AND event.round >= ?
               AND event.type IN ('LairTurnStarted', 'lair_action_used')
               AND NOT EXISTS (
                 SELECT 1 FROM combat_event undo
                 JOIN combat_event original ON original.id::text = undo.payload->>'entryId'
                 WHERE undo.encounter_id = event.encounter_id AND undo.type = 'ActionUndone'
                   AND original.encounter_id = event.encounter_id AND original.action_id = event.action_id
               )
             ORDER BY event.seq
            """)
        .params(encounter, sinceRound)
        .query(this::event)
        .list();
  }

  public Long timeOfDeath(UUID encounter, UUID combatant) {
    return jdbc.sql(
            """
        SELECT game_time_seconds FROM combat_event
        WHERE encounter_id = ? AND type = 'CreatureDied' AND payload->>'combatantId' = ?
        ORDER BY seq DESC LIMIT 1
        """)
        .params(encounter, combatant.toString())
        .query(Long.class)
        .optional()
        .orElse(null);
  }

  public Long characterTimeOfDeath(UUID campaign, UUID character) {
    return jdbc.sql(
            """
        SELECT max(death) FROM (
            SELECT ce.game_time_seconds AS death
            FROM combat_event ce JOIN combatant c ON c.encounter_id = ce.encounter_id
            JOIN encounter e ON e.id = c.encounter_id
            WHERE e.campaign_id = ? AND c.character_id = ? AND ce.type = 'CreatureDied'
              AND ce.payload->>'combatantId' = c.id::text
            UNION ALL
            SELECT game_time_seconds FROM campaign_event
            WHERE campaign_id = ? AND type = 'SceneSpellEvent' AND payload->>'eventType' = 'CreatureDied'
              AND payload->'data'->>'combatantId' = ?
        ) deaths
        """)
        .params(campaign, character, campaign, character.toString())
        .query(Long.class)
        .single();
  }

  public boolean hasRunning(UUID campaign) {
    return jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM encounter
          WHERE campaign_id = ? AND state IN ('INITIATIVE', 'ACTIVE'))
        """)
        .param(campaign)
        .query(Boolean.class)
        .single();
  }

  public boolean hasRunning(UUID campaign, UUID except) {
    return jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM encounter
          WHERE campaign_id = ? AND id <> ? AND state IN ('INITIATIVE', 'ACTIVE'))
        """)
        .params(campaign, except)
        .query(Boolean.class)
        .single();
  }

  public void create(UUID campaign, UUID id, String name, boolean inLair, UUID mapId) {
    jdbc.sql(
            """
        INSERT INTO encounter (id,campaign_id,name,state,round,budget,version,in_lair,map_id)
        VALUES (?,?,?,'SETUP',0,CAST(? AS jsonb),0,?,?)
        """)
        .params(id, campaign, name, json.writeValueAsString(TurnBudget.start()), inLair, mapId)
        .update();
  }

  public void update(Table table, long version) {
    jdbc.sql(
            """
        UPDATE encounter SET state=?, round=?, acting_id=?, budget=CAST(? AS jsonb), version=?, map_id=?
        WHERE id=?
        """)
        .params(
            table.phase().name(),
            table.round(),
            table.acting(),
            json.writeValueAsString(table.budget()),
            version,
            table.mapId(),
            table.id())
        .update();
  }

  public List<Entry> entries(UUID encounter) {
    return jdbc.sql(
            """
        SELECT id, character_id, monster_key, ordinal, initiative::integer, tie_order::integer, tactics::text, npc_vitals::text,
               form, legendary_points, controller_user_id, created, regen_suppressed, dying_by_trait, in_sunlight,
               resources_spent::text, breath_state, breath_started_at_clock, breath_rounds_left, suffocating, underwater, light_override, cell_column, cell_row, sunlight_override
        FROM combatant WHERE encounter_id = ? ORDER BY ordinal
        """)
        .param(encounter)
        .query(
            (row, index) -> {
              String vitals = row.getString(8);
              Long rounds = row.getObject(19, Long.class);
              return new Entry(
                  row.getObject(1, UUID.class),
                  row.getObject(2, UUID.class),
                  row.getString(3),
                  row.getInt(4),
                  row.getObject(5, Integer.class),
                  row.getObject(6, Integer.class),
                  json.readValue(row.getString(7), Tactics.class),
                  vitals == null ? null : json.readValue(vitals, Vitals.class),
                  new MonsterState(
                      row.getString(9),
                      row.getInt(10),
                      row.getObject(11, UUID.class),
                      row.getBoolean(12),
                      row.getBoolean(13),
                      row.getBoolean(14),
                      row.getBoolean(15),
                      json.readValue(
                          row.getString(16),
                          new tools.jackson.core.type.TypeReference<
                              java.util.Map<String, Integer>>() {}),
                      row.getObject("sunlight_override", Boolean.class)),
                  new Breath(
                      Breath.State.valueOf(row.getString(17)),
                      row.getObject(18, Long.class),
                      rounds == null ? null : Math.toIntExact(rounds),
                      row.getBoolean(20)),
                  row.getBoolean(21),
                  row.getString(22) == null
                      ? null
                      : com.github.sbadolankaur.rpg.engine.light.LightLevel.valueOf(
                          row.getString(22)),
                  row.getObject(23) == null ? null : new Cell(row.getInt(23), row.getInt(24)));
            })
        .list();
  }

  public void add(UUID encounter, Entry entry) {
    jdbc.sql(
            """
        INSERT INTO combatant (id,encounter_id,character_id,monster_key,ordinal,initiative,tie_order,tactics,npc_vitals,
            form,legendary_points,controller_user_id,created,regen_suppressed,dying_by_trait,in_sunlight,resources_spent,sunlight_override)
        VALUES (?,?,?,?,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),?,?,?,?,?,?,?,CAST(? AS jsonb),?)
        """)
        .params(
            entry.id(),
            encounter,
            entry.character(),
            entry.monster(),
            entry.ordinal(),
            entry.initiative(),
            entry.tie(),
            json.writeValueAsString(entry.tactics()),
            entry.npcVitals() == null ? null : json.writeValueAsString(entry.npcVitals()),
            entry.state().form(),
            entry.state().legendaryPoints(),
            entry.state().controller(),
            entry.state().created(),
            entry.state().regenSuppressed(),
            entry.state().dyingByTrait(),
            entry.state().inSunlight(),
            json.writeValueAsString(entry.state().spent()),
            entry.state().sunlightOverride())
        .update();
  }

  public void update(Entry entry) {
    jdbc.sql(
            """
        UPDATE combatant SET initiative=?, tie_order=?, tactics=CAST(? AS jsonb), npc_vitals=CAST(? AS jsonb),
            form=?, legendary_points=?, controller_user_id=?, regen_suppressed=?, dying_by_trait=?, in_sunlight=?, resources_spent=CAST(? AS jsonb),
            breath_state=?, breath_started_at_clock=?, breath_rounds_left=?, suffocating=?, underwater=?, light_override=?, cell_column=?, cell_row=?, sunlight_override=?
        WHERE id=?
        """)
        .params(
            entry.initiative(),
            entry.tie(),
            json.writeValueAsString(entry.tactics()),
            entry.npcVitals() == null ? null : json.writeValueAsString(entry.npcVitals()),
            entry.state().form(),
            entry.state().legendaryPoints(),
            entry.state().controller(),
            entry.state().regenSuppressed(),
            entry.state().dyingByTrait(),
            entry.state().inSunlight(),
            json.writeValueAsString(entry.state().spent()),
            entry.breath().state().name(),
            entry.breath().heldSince(),
            entry.breath().roundsLeft(),
            entry.breath().suffocating(),
            entry.underwater(),
            entry.lightOverride() == null ? null : entry.lightOverride().name(),
            entry.position() == null ? null : entry.position().column(),
            entry.position() == null ? null : entry.position().row(),
            entry.state().sunlightOverride(),
            entry.id())
        .update();
  }

  public record QueuedCreature(
      UUID id, String monster, int count, UUID controller, boolean vanishes, long controlUntil) {}

  public void queueCreature(
      UUID campaign,
      UUID id,
      String monster,
      int count,
      UUID controller,
      boolean vanishes,
      long controlUntil,
      String spell) {
    jdbc.sql(
            """
            INSERT INTO queued_creature (id, campaign_id, monster_key, creature_count, controller_user_id, vanishes, control_until, spell_key, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, now())
            """)
        .params(id, campaign, monster, count, controller, vanishes, controlUntil, spell)
        .update();
  }

  public List<QueuedCreature> queuedCreatures(UUID campaign) {
    return jdbc.sql(
            """
            SELECT id, monster_key, creature_count, controller_user_id, vanishes, control_until FROM queued_creature
            WHERE campaign_id = ? ORDER BY created_at, id
            """)
        .param(campaign)
        .query(
            (row, index) ->
                new QueuedCreature(
                    row.getObject(1, UUID.class),
                    row.getString(2),
                    row.getInt(3),
                    row.getObject(4, UUID.class),
                    row.getBoolean(5),
                    row.getLong(6)))
        .list();
  }

  public void clearQueuedCreatures(UUID campaign, UUID controller, String spell) {
    jdbc.sql(
            "DELETE FROM queued_creature WHERE campaign_id = ? AND controller_user_id = ? AND spell_key = ?")
        .params(campaign, controller, spell)
        .update();
  }

  public void clearQueuedCreatures(UUID campaign) {
    jdbc.sql("DELETE FROM queued_creature WHERE campaign_id = ?").param(campaign).update();
  }

  public void remove(UUID encounter, UUID id) {
    jdbc.sql("DELETE FROM combatant WHERE encounter_id = ? AND id = ?")
        .params(encounter, id)
        .update();
  }

  public Optional<Replay> action(UUID encounter, UUID action) {
    return jdbc.sql(
            """
        SELECT actor_id,request_hash,result::text,version FROM encounter_action
        WHERE encounter_id = ? AND action_id = ?
        """)
        .params(encounter, action)
        .query(
            (row, index) ->
                new Replay(
                    row.getObject(1, UUID.class),
                    row.getBytes(2),
                    json.readTree(row.getString(3)),
                    row.getLong(4)))
        .optional();
  }

  public Optional<Replay> reactionAction(UUID campaign, UUID window, UUID action) {
    return jdbc.sql(
            """
        SELECT a.actor_id, a.request_hash, a.result::text, a.version
        FROM encounter_action a JOIN encounter e ON a.encounter_id = e.id
        WHERE e.campaign_id = ? AND a.action_id = ?
          AND a.result->>'reactionWindowId' = ?
        """)
        .params(campaign, action, window.toString())
        .query(
            (row, index) ->
                new Replay(
                    row.getObject(1, UUID.class),
                    row.getBytes(2),
                    json.readTree(row.getString(3)),
                    row.getLong(4)))
        .optional();
  }

  public void action(
      UUID encounter,
      UUID action,
      UUID actor,
      byte[] hash,
      JsonNode result,
      JsonNode settings,
      long version) {
    jdbc.sql(
            """
        INSERT INTO encounter_action (encounter_id,action_id,actor_id,request_hash,result,version,settings_read)
        VALUES (?,?,?,?,CAST(? AS jsonb),?,CAST(? AS jsonb))
        """)
        .params(encounter, action, actor, hash, result.toString(), version, settings.toString())
        .update();
  }

  public UUID event(
      UUID encounter,
      UUID action,
      long seconds,
      int round,
      String type,
      String audience,
      UUID recipient,
      JsonNode payload) {
    UUID id = ServerIds.at(Instant.now());
    jdbc.sql(
            """
        INSERT INTO combat_event
            (id,encounter_id,action_id,game_time_seconds,round,type,audience,player_ids,payload)
        VALUES (?,?,?,?,?,?,?,CASE WHEN CAST(? AS uuid) IS NULL THEN '{}'::uuid[] ELSE ARRAY[CAST(? AS uuid)] END,
                CAST(? AS jsonb))
        """)
        .params(
            id,
            encounter,
            action,
            seconds,
            round,
            type,
            audience,
            recipient,
            recipient,
            payload.toString())
        .update();
    notifier.changed(EncounterNotifier.Scope.ENCOUNTER, encounter, audience, recipient);
    return id;
  }

  public Optional<Event> visibleLogEntry(UUID encounter, UUID reader, UUID entry) {
    return jdbc.sql(
            "SELECT "
                + EVENT_COLUMNS
                + " FROM combat_event AS event "
                + """
        WHERE encounter_id = ? AND id = ?
          AND type = 'PlayerCombatLine' AND audience = 'PLAYERS' AND ? = ANY(player_ids)
        """)
        .params(encounter, entry, reader)
        .query(this::event)
        .optional();
  }

  public List<Event> playerLog(UUID encounter, UUID viewer, long before, int limit) {
    return jdbc.sql(
            "SELECT "
                + EVENT_COLUMNS
                + " FROM combat_event AS event "
                + """
        WHERE encounter_id = ? AND seq < ? AND type = 'PlayerCombatLine'
          AND audience = 'PLAYERS' AND ? = ANY(player_ids)
        ORDER BY seq DESC LIMIT ?
        """)
        .params(encounter, before, viewer, limit)
        .query(this::event)
        .list();
  }

  public List<Event> log(UUID encounter, UUID reader, boolean dm, long before, int limit) {
    return jdbc.sql(
            "SELECT "
                + EVENT_COLUMNS
                + " FROM combat_event AS event "
                + """
        WHERE encounter_id = ? AND seq < ?
        AND (? OR audience = 'ALL' OR (audience = 'PLAYERS' AND ? = ANY(player_ids)))
        ORDER BY seq DESC LIMIT ?
        """)
        .params(encounter, before, dm, reader, limit)
        .query(this::event)
        .list();
  }

  public List<JsonNode> committedPreimages(UUID encounter) {
    return jdbc.sql(
            """
        SELECT e.payload->'actionPreimage'
        FROM combat_event e
        WHERE e.encounter_id = ? AND e.audience = 'DM' AND jsonb_exists(e.payload, 'actionPreimage')
        AND NOT EXISTS (
          SELECT 1 FROM combat_event u WHERE u.encounter_id = e.encounter_id
          AND u.type IN ('ActionUndone', 'CorrectionUndone') AND u.payload->>'entryId' = e.id::text
        )
        ORDER BY e.seq
        """)
        .param(encounter)
        .query((row, index) -> json.readTree(row.getString(1)))
        .list();
  }

  public Optional<Recap> latestRecap(UUID encounter) {
    return jdbc.sql(
            """
        SELECT payload FROM combat_event WHERE encounter_id = ? AND type = 'EncounterEnded'
        ORDER BY seq DESC LIMIT 1
        """)
        .param(encounter)
        .query(
            (row, index) -> {
              var payload = json.readTree(row.getString(1));
              return new Recap(
                  payload.path("rounds").asInt(),
                  payload.path("fallen").valueStream().map(JsonNode::asString).toList(),
                  payload.path("resourcesSpent").properties().stream()
                      .collect(
                          java.util.stream.Collectors.toMap(
                              java.util.Map.Entry::getKey, item -> item.getValue().asInt())));
            })
        .optional();
  }

  public boolean eventExists(UUID encounter, UUID event) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM combat_event WHERE encounter_id = ? AND id = ?)")
        .params(encounter, event)
        .query(Boolean.class)
        .single();
  }

  public Optional<JsonNode> unusedSpellRoll(UUID encounter, UUID rollId, UUID targetId) {
    return jdbc.sql(
            """
        SELECT roll.payload FROM combat_event roll
        WHERE roll.encounter_id = ? AND roll.id = ? AND roll.type = 'SpellEffectRolled'
        AND NOT EXISTS (
          SELECT 1 FROM combat_event origin
          JOIN combat_event undone ON undone.encounter_id = origin.encounter_id
            AND undone.type IN ('ActionUndone', 'CorrectionUndone')
            AND undone.payload->>'entryId' = origin.id::text
          WHERE origin.encounter_id = roll.encounter_id AND origin.action_id = roll.action_id
        )
        AND NOT EXISTS (
          SELECT 1 FROM combat_event applied
          WHERE applied.encounter_id = roll.encounter_id AND applied.type = 'SpellRollApplied'
            AND applied.payload->>'rollId' = roll.id::text AND applied.payload->>'targetId' = ?
            AND NOT EXISTS (
              SELECT 1 FROM combat_event undone WHERE undone.encounter_id = applied.encounter_id
                AND undone.type = 'ActionUndone' AND undone.payload->>'entryId' = applied.id::text
            )
        )
        """)
        .params(encounter, rollId, targetId.toString())
        .query((row, index) -> json.readTree(row.getString(1)))
        .optional();
  }

  public Optional<Event> latestReversible(UUID encounter) {
    return jdbc.sql(
            "SELECT "
                + EVENT_COLUMNS
                + " FROM combat_event AS event "
                + """
        WHERE encounter_id = ? AND audience = 'DM' ORDER BY seq DESC LIMIT 1
        """)
        .param(encounter)
        .query(this::event)
        .optional()
        .filter(
            row ->
                row.payload().has("actionPreimage")
                    || row.type().equals("CorrectionApplied")
                    || row.type().equals("AttackResolved"));
  }

  private Table table(ResultSet row, int index) throws SQLException {
    return new Table(
        row.getObject(1, UUID.class),
        row.getObject(2, UUID.class),
        row.getString(3),
        Phase.valueOf(row.getString(4)),
        row.getInt(5),
        row.getObject(6, UUID.class),
        json.readValue(row.getString(7), TurnBudget.class),
        row.getLong(8),
        row.getBoolean(9),
        row.getObject(10, UUID.class));
  }

  private Event event(ResultSet row, int index) throws SQLException {
    return new Event(
        row.getObject(1, UUID.class),
        row.getLong(2),
        row.getLong(3),
        row.getInt(4),
        row.getString(5),
        row.getString(6),
        json.readTree(row.getString(7)),
        row.getString(8));
  }

  public record Replay(UUID actor, byte[] hash, JsonNode result, long version) {}

  public record Event(
      UUID id,
      long sequence,
      long gameSeconds,
      int round,
      String type,
      String audience,
      JsonNode payload,
      String annotation) {
    public JsonNode displayPayload() {
      if (!payload.has("actionPreimage")) return payload;
      var display = (tools.jackson.databind.node.ObjectNode) payload.deepCopy();
      display.remove("actionPreimage");
      return display;
    }
  }
}
