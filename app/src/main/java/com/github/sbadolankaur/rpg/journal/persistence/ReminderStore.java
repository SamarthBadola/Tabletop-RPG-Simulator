package com.github.sbadolankaur.rpg.journal.persistence;

import com.github.sbadolankaur.rpg.campaign.application.ReminderPreview.Crossing;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder.Draft;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder.Status;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder.Trigger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReminderStore {
  private static final String IN_CURRENT_SCENE =
      """
      AND (r.scene_id IS NULL OR EXISTS (
          SELECT 1 FROM scene WHERE campaign_id = :campaign AND id = r.scene_id AND active))
      """;
  private final JdbcClient jdbc;

  ReminderStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<SceneChoice> scenes(UUID campaign) {
    return jdbc.sql("SELECT id, name FROM scene WHERE campaign_id = ? ORDER BY name, id")
        .param(campaign)
        .query((row, index) -> new SceneChoice(row.getObject(1, UUID.class), row.getString(2)))
        .list();
  }

  public boolean hasScene(UUID campaign, UUID scene) {
    return jdbc.sql("SELECT EXISTS(SELECT 1 FROM scene WHERE campaign_id = ? AND id = ?)")
        .params(campaign, scene)
        .query(Boolean.class)
        .single();
  }

  public void create(UUID campaign, UUID id, Draft draft, long now) {
    jdbc.sql(
            """
        INSERT INTO story_reminder
          (id, campaign_id, trigger, scene_id, game_time_seconds, note, public_text, audience,
           player_ids, created_game_time)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(string_to_array(?, ',') AS uuid[]), ?)
        """)
        .params(
            id,
            campaign,
            draft.trigger().name(),
            draft.sceneId(),
            draft.gameTime(),
            draft.note(),
            draft.publicText(),
            draft.audience().scope().name(),
            JournalStore.playerKeys(draft.audience()),
            now)
        .update();
  }

  public void mark(UUID campaign, UUID id, Status status, UUID journalEntry) {
    jdbc.sql(
            "UPDATE story_reminder SET status = ?, revealed_entry_id = ? WHERE campaign_id = ? AND id = ?")
        .params(status.name(), journalEntry, campaign, id)
        .update();
  }

  public Optional<StoryReminder> find(UUID campaign, UUID id) {
    return jdbc.sql("SELECT * FROM story_reminder WHERE campaign_id = ? AND id = ?")
        .params(campaign, id)
        .query(this::reminder)
        .optional();
  }

  public List<StoryReminder> available(UUID campaign) {
    return jdbc.sql(
            """
        SELECT * FROM story_reminder WHERE campaign_id = ? AND status IN ('OPEN', 'LATER')
        ORDER BY created_at, id
        """)
        .param(campaign)
        .query(this::reminder)
        .list();
  }

  public List<Crossing> crossings(UUID campaign, long start, long end) {
    return jdbc.sql(
            """
        SELECT r.id, r.note, r.game_time_seconds FROM story_reminder r
        WHERE r.campaign_id = :campaign AND r.status = 'OPEN' AND r.trigger = 'TIME'
          AND r.game_time_seconds > :start AND r.game_time_seconds <= :end
        """
                + IN_CURRENT_SCENE
                + " ORDER BY r.game_time_seconds, r.created_at, r.id")
        .param("campaign", campaign)
        .param("start", start)
        .param("end", end)
        .query(
            (row, index) ->
                new Crossing(
                    row.getObject(1, UUID.class),
                    row.getString(2),
                    row.getLong(3),
                    row.getLong(3) - start))
        .list();
  }

  public Optional<StoryReminder> next(UUID campaign, long gameTime) {
    return jdbc.sql(
            """
        SELECT r.* FROM story_reminder r
        WHERE r.campaign_id = :campaign AND r.status = 'OPEN'
        """
                + IN_CURRENT_SCENE
                + """
        AND CASE r.trigger
          WHEN 'TIME' THEN r.game_time_seconds > r.created_game_time AND r.game_time_seconds <= :time
          WHEN 'ARRIVAL' THEN EXISTS (
            SELECT 1 FROM campaign_event e JOIN scene s
              ON s.campaign_id = e.campaign_id AND s.active AND s.id::text = e.payload->>'sceneId'
            WHERE e.campaign_id = :campaign AND e.type = 'SceneActivated' AND e.log_sequence > r.created_log_sequence
              AND (r.scene_id IS NULL OR r.scene_id = s.id))
          WHEN 'COMBAT_END' THEN EXISTS (
            SELECT 1 FROM combat_event ce JOIN encounter en ON en.id = ce.encounter_id
            WHERE en.campaign_id = :campaign AND ce.type = 'EncounterEnded' AND ce.log_sequence > r.created_log_sequence
              AND (r.scene_id IS NULL OR r.scene_id = en.scene_id))
          WHEN 'REST' THEN EXISTS (
            SELECT 1 FROM campaign_event e WHERE e.campaign_id = :campaign
              AND e.type IN ('RestCompleted', 'RestInterrupted') AND e.log_sequence > r.created_log_sequence
              AND (r.scene_id IS NULL OR r.scene_id::text = (
                SELECT place.payload->>'sceneId' FROM campaign_event place
                WHERE place.campaign_id = e.campaign_id AND place.seq < e.seq
                  AND place.type IN ('SceneActivated', 'SessionEnded')
                ORDER BY place.seq DESC LIMIT 1)))
        END
        ORDER BY r.game_time_seconds NULLS LAST, r.created_at, r.id LIMIT 1
        """)
        .param("campaign", campaign)
        .param("time", gameTime)
        .query(this::reminder)
        .optional();
  }

  private StoryReminder reminder(ResultSet row, int index) throws SQLException {
    var draft =
        new Draft(
            Trigger.valueOf(row.getString("trigger")),
            row.getObject("scene_id", UUID.class),
            row.getObject("game_time_seconds", Long.class),
            row.getString("note"),
            row.getString("public_text"),
            JournalStore.audience(row));
    return new StoryReminder(
        row.getObject("id", UUID.class),
        draft,
        Status.valueOf(row.getString("status")),
        row.getObject("revealed_entry_id", UUID.class));
  }

  public record SceneChoice(UUID id, String name) {}
}
