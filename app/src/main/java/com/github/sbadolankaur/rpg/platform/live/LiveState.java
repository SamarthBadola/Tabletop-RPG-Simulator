package com.github.sbadolankaur.rpg.platform.live;

import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier.Change;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier.Scope;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty("features.player-live-view")
class LiveState {
  private final JdbcClient jdbc;

  LiveState(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  DmState current(UUID campaign) {
    return jdbc.sql(
            """
        SELECT encounter.id, encounter.version, game_clock.version
        FROM game_clock
        LEFT JOIN encounter ON encounter.campaign_id = game_clock.campaign_id
          AND encounter.state IN ('INITIATIVE', 'ACTIVE')
        WHERE game_clock.campaign_id = ?
        """)
        .param(campaign)
        .query(
            (row, index) ->
                new DmState(
                    row.getObject(1, UUID.class), row.getObject(2, Long.class), row.getLong(3)))
        .single();
  }

  Optional<Version> version(Change change) {
    String query =
        change.scope() == Scope.ENCOUNTER
            ? "SELECT campaign_id, version FROM encounter WHERE id = ?"
            : "SELECT campaign_id, version FROM game_clock WHERE campaign_id = ?";
    return jdbc.sql(query)
        .param(change.id())
        .query((row, index) -> new Version(row.getObject(1, UUID.class), row.getLong(2)))
        .optional();
  }

  record DmState(UUID encounterId, Long encounterVersion, long campaignVersion) {}

  record PlayerState(UUID encounterId) {}

  record Version(UUID campaignId, long version) {}
}
