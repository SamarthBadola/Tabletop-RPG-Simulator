package com.github.sbadolankaur.rpg.campaign.persistence;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Clock;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CommandStore {
  private final JdbcClient jdbc;
  private final EncounterNotifier notifier;

  public CommandStore(JdbcClient jdbc, EncounterNotifier notifier) {
    this.jdbc = jdbc;
    this.notifier = notifier;
  }

  public Clock clock(UUID campaign, boolean lock) {
    String query = "SELECT game_seconds, version FROM game_clock WHERE campaign_id = ?";
    return jdbc.sql(lock ? query + " FOR UPDATE" : query)
        .param(campaign)
        .query((r, i) -> new Clock(r.getLong(1), r.getLong(2)))
        .single();
  }

  public void updateClock(UUID campaign, long before, long seconds, long version) {
    jdbc.sql("UPDATE game_clock SET game_seconds = ?, version = ? WHERE campaign_id = ?")
        .params(seconds, version, campaign)
        .update();
    if (before != seconds) {
      long earlier = Math.min(before, seconds);
      long later = Math.max(before, seconds);
      jdbc.sql(
              """
          UPDATE scene AS active_scene SET light_version = light_version + 1
          WHERE active_scene.campaign_id = ? AND active_scene.active
            AND (EXISTS (
              SELECT 1 FROM inventory_item AS item
              LEFT JOIN player_character AS holder ON holder.id = item.player_character_id
              LEFT JOIN encounter AS battlefield ON battlefield.id = item.ground_encounter_id
              WHERE item.light_ends_at > ? AND item.light_ends_at <= ?
                AND item.container_id IS NULL
                AND (holder.campaign_id = active_scene.campaign_id
                  OR item.ground_scene_id = active_scene.id
                  OR (battlefield.campaign_id = active_scene.campaign_id AND battlefield.state <> 'FINISHED'))
            ) OR EXISTS (
              SELECT 1 FROM spell_light AS spell
              WHERE spell.campaign_id = active_scene.campaign_id AND spell.ends_at > ? AND spell.ends_at <= ?
            ))
          """)
          .params(campaign, earlier, later, earlier, later)
          .update();
    }
  }

  public Optional<SavedAction> action(UUID campaign, UUID id) {
    return jdbc.sql(
            """
        SELECT actor_user_id, request_hash, result::text FROM campaign_action
        WHERE campaign_id = ? AND action_id = ?
        """)
        .params(campaign, id)
        .query((r, i) -> new SavedAction(r.getObject(1, UUID.class), r.getBytes(2), r.getString(3)))
        .optional();
  }

  public void saveAction(
      UUID campaign,
      UUID id,
      UUID actor,
      byte[] hash,
      String kind,
      String result,
      String settingsRead,
      OffsetDateTime now) {
    jdbc.sql(
            """
        INSERT INTO campaign_action (campaign_id, action_id, actor_user_id, request_hash, kind,
                                     result, settings_read, created_at)
        VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?)
        """)
        .params(campaign, id, actor, hash, kind, result, settingsRead, now)
        .update();
  }

  public long nextEffectCreationOrder() {
    return jdbc.sql("SELECT nextval('clock_effect_creation_order')").query(Long.class).single();
  }

  public long nextEventSequence(UUID campaign) {
    return jdbc.sql("SELECT COALESCE(MAX(seq), 0) + 1 FROM campaign_event WHERE campaign_id = ?")
        .param(campaign)
        .query(Long.class)
        .single();
  }

  public void addEvent(
      UUID campaign,
      long sequence,
      UUID id,
      String type,
      long seconds,
      String audience,
      String payload,
      OffsetDateTime now) {
    addEvent(campaign, sequence, id, type, seconds, audience, payload, now, null);
  }

  public void addEvent(
      UUID campaign,
      long sequence,
      UUID id,
      String type,
      long seconds,
      String audience,
      String payload,
      OffsetDateTime now,
      UUID recipient) {
    jdbc.sql(
            """
        INSERT INTO campaign_event (campaign_id, seq, action_id, type, game_time_seconds, audience, payload, created_at, player_ids)
        VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?,
          CASE WHEN CAST(? AS uuid) IS NULL THEN '{}'::uuid[] ELSE ARRAY[CAST(? AS uuid)] END)
        """)
        .params(campaign, sequence, id, type, seconds, audience, payload, now, recipient, recipient)
        .update();
    notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, audience, recipient);
  }

  public List<EventSummary> recentEvents(UUID campaign, UUID actor, boolean dm) {
    return jdbc.sql(
            """
        SELECT type, game_time_seconds, COALESCE(payload->'data'->>'text', payload->>'material') FROM campaign_event
        WHERE campaign_id = ? AND (? OR audience = 'ALL' OR (audience = 'PLAYERS' AND ? = ANY(player_ids)))
        ORDER BY seq DESC LIMIT 10
        """)
        .params(campaign, dm, actor)
        .query((r, i) -> new EventSummary(r.getString(1), r.getLong(2), r.getString(3)))
        .list();
  }

  public List<LogEntry> logPage(UUID campaign, long before, int limit, String types) {
    return jdbc.sql(
            """
        SELECT sequence, entry_id, type, summary, game_time_seconds, username, roll_total
        FROM (
          SELECT event.log_sequence AS sequence, CAST(event.id AS text) AS entry_id, event.type,
                 COALESCE(event.payload->'data'->>'text', event.payload->>'material') AS summary,
                 event.game_time_seconds, member.username,
                 event.payload->'data'->'roll'->>'total' AS roll_total
          FROM campaign_event AS event
          JOIN campaign_action AS action USING (campaign_id, action_id)
          JOIN app_user AS member ON member.id = action.actor_user_id
          WHERE event.campaign_id = :campaign AND event.log_sequence < :before
          UNION ALL
          SELECT event.log_sequence, CAST(event.id AS text), event.type,
                 COALESCE(event.payload->>'purpose', event.payload->>'text', event.payload->>'material'),
                 event.game_time_seconds, member.username, event.payload->'roll'->>'total'
          FROM combat_event AS event
          JOIN encounter_action AS action USING (encounter_id, action_id)
          JOIN encounter AS encounter ON encounter.id = event.encounter_id
          JOIN app_user AS member ON member.id = action.actor_id
          WHERE encounter.campaign_id = :campaign AND event.log_sequence < :before
        ) AS log
        WHERE :types = '' OR type = ANY(string_to_array(:types, ','))
        ORDER BY sequence DESC LIMIT :limit
        """)
        .param("campaign", campaign)
        .param("before", before)
        .param("types", types)
        .param("limit", limit)
        .query(
            (row, index) ->
                new LogEntry(
                    row.getLong(1),
                    row.getString(2),
                    row.getString(3),
                    row.getString(4),
                    row.getLong(5),
                    row.getString(6),
                    row.getString(7)))
        .list();
  }

  public record LogEntry(
      long sequence,
      String id,
      String type,
      String summary,
      long gameSeconds,
      String username,
      String rollTotal) {}

  public List<String> sceneSpellResults(UUID campaign, UUID scene) {
    return jdbc.sql(
            """
        SELECT payload::text FROM campaign_event
        WHERE campaign_id = ? AND audience = 'DM' AND type = 'SceneSpellResolved'
          AND payload->>'sceneId' = ?
        ORDER BY seq DESC LIMIT 12
        """)
        .params(campaign, scene.toString())
        .query(String.class)
        .list();
  }

  public record SavedAction(UUID actor, byte[] hash, String result) {}

  public record EventSummary(String type, long gameSeconds, String text) {}
}
