package com.github.sbadolankaur.rpg.journal.persistence;

import com.github.sbadolankaur.rpg.journal.application.JournalCandidate;
import com.github.sbadolankaur.rpg.journal.application.JournalCandidate.Decision;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JournalCandidateStore {
  private static final String SOURCES =
      """
      WITH source_events AS (
        SELECT log_sequence, game_time_seconds, type
        FROM campaign_event
        WHERE campaign_id = :campaign
          AND type IN ('SessionStarted', 'SessionEnded', 'SceneActivated', 'CharacterLeveledUp')
        UNION ALL
        SELECT log_sequence, game_time_seconds, 'CreatureDied' AS type
        FROM campaign_event
        WHERE campaign_id = :campaign
          AND type IN ('SceneSpellEvent', 'SceneEnvironmentEvent')
          AND payload->>'eventType' = 'CreatureDied'
        UNION ALL
        SELECT c.log_sequence, c.game_time_seconds, c.type
        FROM combat_event c JOIN encounter e ON e.id = c.encounter_id
        WHERE e.campaign_id = :campaign AND c.type = 'CreatureDied'
      )
      SELECT e.log_sequence, e.game_time_seconds, e.type
      FROM source_events e
      WHERE
      """;
  private final JdbcClient jdbc;

  JournalCandidateStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<JournalCandidate> pending(UUID campaign) {
    return jdbc.sql(
            SOURCES
                + """
        NOT EXISTS (
          SELECT 1 FROM journal_candidate_review r
          WHERE r.campaign_id = :campaign AND r.source_sequence = e.log_sequence
        )
        ORDER BY e.log_sequence DESC LIMIT 200
        """)
        .param("campaign", campaign)
        .query(this::candidate)
        .list();
  }

  public Optional<JournalCandidate> find(UUID campaign, long sequence) {
    return jdbc.sql(SOURCES + " e.log_sequence = :sequence")
        .param("campaign", campaign)
        .param("sequence", sequence)
        .query(this::candidate)
        .optional();
  }

  public boolean resolved(UUID campaign, long sequence) {
    return jdbc.sql(
            """
        SELECT EXISTS (
          SELECT 1 FROM journal_candidate_review WHERE campaign_id = ? AND source_sequence = ?
        )
        """)
        .params(campaign, sequence)
        .query(Boolean.class)
        .single();
  }

  public void resolve(UUID campaign, long sequence, Decision decision, UUID entry) {
    jdbc.sql(
            """
        INSERT INTO journal_candidate_review (campaign_id, source_sequence, decision, journal_entry_id)
        VALUES (?, ?, ?, ?)
        """)
        .params(campaign, sequence, decision.name(), entry)
        .update();
  }

  private JournalCandidate candidate(ResultSet row, int index) throws SQLException {
    return new JournalCandidate(
        row.getLong("log_sequence"),
        JournalCandidate.Origin.valueOf(row.getString("type")),
        row.getLong("game_time_seconds"));
  }
}
