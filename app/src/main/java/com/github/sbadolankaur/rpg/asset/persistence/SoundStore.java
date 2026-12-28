package com.github.sbadolankaur.rpg.asset.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SoundStore {
  private static final String TRACKS =
      """
      SELECT s.id, s.name, s.kind, s.plays_on, s.duration_millis,
             a.content_hash, a.media_type, a.size_bytes
      FROM campaign_sound s JOIN asset a USING (campaign_id, content_hash)
      WHERE s.campaign_id = ?
      """;
  private final JdbcClient jdbc;

  SoundStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<Track> list(UUID campaign) {
    return jdbc.sql(TRACKS + " ORDER BY s.name, s.id").param(campaign).query(this::track).list();
  }

  public Optional<Track> track(UUID campaign, UUID id) {
    return jdbc.sql(TRACKS + " AND s.id = ?").params(campaign, id).query(this::track).optional();
  }

  public List<EffectCue> recentEffects(UUID campaign) {
    return jdbc.sql(
            """
        SELECT event.log_sequence, sound.id
        FROM combat_event event JOIN encounter fight ON fight.id = event.encounter_id
        LEFT JOIN campaign_sound sound ON sound.campaign_id = fight.campaign_id
           AND sound.plays_on = CASE
               WHEN event.type = 'DamageTaken' AND EXISTS (
                 SELECT 1 FROM jsonb_each_text(CASE WHEN jsonb_typeof(event.payload->'damage') = 'object'
                     THEN event.payload->'damage' ELSE '{}'::jsonb END) damage
                 WHERE damage.value ~ '^[1-9][0-9]*$'
               ) THEN 'hit'
               WHEN event.type IN ('AttackResolved', 'SpellAttackCover')
                   AND event.payload->>'hit' = 'false' THEN 'miss'
               WHEN event.type IN ('HitPointsRegained', 'RegenerationRegained')
                   AND event.payload->>'amount' ~ '^[1-9][0-9]*$' THEN 'heal'
               WHEN event.type = 'StableRecovered' THEN 'heal' END
        WHERE fight.campaign_id = ? AND event.type IN ('DamageTaken', 'AttackResolved',
            'SpellAttackCover', 'HitPointsRegained', 'RegenerationRegained', 'StableRecovered')
        ORDER BY event.log_sequence DESC LIMIT 50
        """)
        .param(campaign)
        .query(
            (row, index) ->
                new EffectCue(row.getLong("log_sequence"), row.getObject("id", UUID.class)))
        .list()
        .reversed();
  }

  public record EffectCue(long sequence, UUID trackId) {}

  public int count(UUID campaign) {
    return jdbc.sql("SELECT count(*) FROM campaign_sound WHERE campaign_id = ?")
        .param(campaign)
        .query(Integer.class)
        .single();
  }

  public void save(
      UUID campaign, UUID id, String name, String kind, String effect, long duration, String hash) {
    jdbc.sql(
            """
        INSERT INTO campaign_sound (campaign_id, id, name, kind, plays_on, duration_millis, content_hash)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (campaign_id, plays_on) DO UPDATE SET
          name = EXCLUDED.name, content_hash = EXCLUDED.content_hash,
          duration_millis = EXCLUDED.duration_millis
        """)
        .params(campaign, id, name, kind, effect, duration, hash)
        .update();
  }

  public Optional<UUID> effectId(UUID campaign, String effect) {
    return jdbc.sql("SELECT id FROM campaign_sound WHERE campaign_id = ? AND plays_on = ?")
        .params(campaign, effect)
        .query(UUID.class)
        .optional();
  }

  public boolean remove(UUID campaign, UUID id) {
    return jdbc.sql("DELETE FROM campaign_sound WHERE campaign_id = ? AND id = ?")
            .params(campaign, id)
            .update()
        != 0;
  }

  private Track track(ResultSet row, int index) throws SQLException {
    return new Track(
        row.getObject("id", UUID.class),
        row.getString("name"),
        row.getString("kind"),
        row.getString("plays_on"),
        row.getLong("duration_millis"),
        row.getString("content_hash"),
        row.getString("media_type"),
        row.getLong("size_bytes"));
  }

  public record Track(
      UUID id,
      String name,
      String kind,
      String playsOn,
      long durationMillis,
      String hash,
      String mediaType,
      long sizeBytes) {}
}
