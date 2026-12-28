package com.github.sbadolankaur.rpg.campaign.persistence;

import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CheckpointStore {
  private static final String LIST =
      """
      SELECT id, label, reason, CAST(slot AS integer) AS slot, game_seconds, created_at, octet_length(snapshot::text) AS bytes
      FROM campaign_checkpoint WHERE campaign_id = ?
      """;
  private final JdbcClient jdbc;
  private final CheckpointState states;

  CheckpointStore(JdbcClient jdbc, CheckpointState states) {
    this.jdbc = jdbc;
    this.states = states;
  }

  public List<Summary> list(UUID campaign) {
    return jdbc.sql(LIST + " ORDER BY slot NULLS LAST, created_at DESC, id DESC")
        .param(campaign)
        .query(
            (r, i) ->
                new Summary(
                    r.getObject("id", UUID.class),
                    r.getString("label"),
                    r.getString("reason"),
                    r.getObject("slot", Integer.class),
                    r.getLong("game_seconds"),
                    r.getObject("created_at", OffsetDateTime.class),
                    r.getLong("bytes")))
        .list();
  }

  public Optional<Integer> freeSlot(UUID campaign) {
    return jdbc.sql(
            """
        SELECT slots.slot FROM generate_series(1, 10) AS slots(slot)
        WHERE NOT EXISTS (SELECT 1 FROM campaign_checkpoint s WHERE s.campaign_id = ? AND s.slot = slots.slot)
        ORDER BY slots.slot LIMIT 1
        """)
        .param(campaign)
        .query(Integer.class)
        .optional();
  }

  public Optional<UUID> occupying(UUID campaign, int slot) {
    return jdbc.sql("SELECT id FROM campaign_checkpoint WHERE campaign_id = ? AND slot = ?")
        .params(campaign, slot)
        .query(UUID.class)
        .optional();
  }

  public UUID save(UUID campaign, String label, String reason, Integer slot, long seconds) {
    UUID id = ServerIds.at(Instant.now());
    String snapshot = states.capture(campaign, seconds);
    jdbc.sql(
            """
        INSERT INTO campaign_checkpoint (campaign_id, id, label, reason, slot, game_seconds, snapshot)
        VALUES (:campaign, :id, :label, :reason, :slot, :seconds, CAST(:snapshot AS jsonb))
        """)
        .param("campaign", campaign)
        .param("id", id)
        .param("label", label)
        .param("reason", reason)
        .param("slot", slot, java.sql.Types.INTEGER)
        .param("seconds", seconds)
        .param("snapshot", snapshot)
        .update();
    jdbc.sql(
            """
        INSERT INTO campaign_checkpoint_pack (campaign_id, checkpoint_id, pack_id)
        SELECT campaign_id, ?, pack_id FROM campaign_pack WHERE campaign_id = ?
        """)
        .params(id, campaign)
        .update();
    if (slot == null) {
      jdbc.sql(
              """
          DELETE FROM campaign_checkpoint WHERE campaign_id = :campaign AND id IN (
            SELECT id FROM campaign_checkpoint WHERE campaign_id = :campaign AND slot IS NULL
            ORDER BY created_at DESC, id DESC OFFSET 30
          )
          """)
          .param("campaign", campaign)
          .update();
    }
    return id;
  }

  public boolean delete(UUID campaign, UUID id) {
    return jdbc.sql("DELETE FROM campaign_checkpoint WHERE campaign_id = ? AND id = ?")
            .params(campaign, id)
            .update()
        == 1;
  }

  public Optional<String> snapshot(UUID campaign, UUID id) {
    return jdbc.sql(
            "SELECT snapshot::text FROM campaign_checkpoint WHERE campaign_id = ? AND id = ?")
        .params(campaign, id)
        .query(String.class)
        .optional();
  }

  public String capture(UUID campaign, long seconds) {
    return states.capture(campaign, seconds);
  }

  public boolean hasArchiveTables(tools.jackson.databind.JsonNode rows) {
    return states.hasArchiveTables(rows);
  }

  public long restore(UUID campaign, String snapshot) {
    return states.restore(campaign, snapshot);
  }

  public record Summary(
      UUID checkpointId,
      String label,
      String reason,
      Integer slot,
      long gameTime,
      OffsetDateTime createdAt,
      long sizeBytes) {}
}
