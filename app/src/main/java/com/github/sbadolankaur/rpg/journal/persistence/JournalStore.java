package com.github.sbadolankaur.rpg.journal.persistence;

import com.github.sbadolankaur.rpg.journal.application.JournalAudience;
import com.github.sbadolankaur.rpg.journal.application.JournalAudience.Scope;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Dm;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Draft;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Kind;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Member;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Status;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JournalStore {
  private static final String VISIBLE =
      " AND (:dm OR audience = 'ALL' OR (audience = 'PLAYERS' AND :viewer = ANY(player_ids)))";
  private final JdbcClient jdbc;

  JournalStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<Member> players(UUID campaign) {
    return jdbc.sql(
            """
        SELECT m.user_id, u.username FROM campaign_member m JOIN app_user u ON u.id = m.user_id
        WHERE m.campaign_id = ? AND m.role = 'PLAYER' ORDER BY u.username, m.user_id
        """)
        .param(campaign)
        .query((row, index) -> new Member(row.getObject(1, UUID.class), row.getString(2)))
        .list();
  }

  public Optional<Dm> find(UUID campaign, UUID id) {
    return jdbc.sql("SELECT * FROM journal_entry WHERE campaign_id = ? AND id = ?")
        .params(campaign, id)
        .query(this::entry)
        .optional();
  }

  public Optional<Position> cursor(UUID campaign, UUID viewer, boolean dm, UUID id, Long sequence) {
    return jdbc.sql(
            "SELECT game_time_seconds, seq FROM journal_entry WHERE campaign_id = :campaign"
                + " AND "
                + (dm ? "seq = :seq" : "id = :id")
                + VISIBLE)
        .param("campaign", campaign)
        .param("viewer", viewer)
        .param("dm", dm)
        .param("id", id)
        .param("seq", sequence)
        .query((row, index) -> new Position(row.getLong(1), row.getLong(2)))
        .optional();
  }

  public List<Dm> page(
      UUID campaign,
      UUID viewer,
      boolean dm,
      Position before,
      Kind kind,
      Status status,
      int limit) {
    return jdbc.sql(
            """
        SELECT * FROM journal_entry WHERE campaign_id = :campaign
        AND (game_time_seconds, seq) < (:time, :seq)
        AND (CAST(:kind AS text) IS NULL OR kind = :kind)
        AND (CAST(:status AS text) IS NULL OR status = :status)
        """
                + VISIBLE
                + " ORDER BY game_time_seconds DESC, seq DESC LIMIT :limit")
        .param("campaign", campaign)
        .param("viewer", viewer)
        .param("dm", dm)
        .param("time", before.gameTime())
        .param("seq", before.sequence())
        .param("kind", kind == null ? null : kind.name())
        .param("status", status == null ? null : status.name())
        .param("limit", limit)
        .query(this::entry)
        .list();
  }

  public void save(UUID campaign, UUID id, Draft draft, long gameTime, boolean edit) {
    var sql =
        edit
            ? """
        UPDATE journal_entry SET kind = :kind, title = :title, body = :body, game_time_seconds = :time,
          status = :status, audience = :audience, player_ids = CAST(string_to_array(:players, ',') AS uuid[])
        WHERE campaign_id = :campaign AND id = :id
        """
            : """
        INSERT INTO journal_entry (id, campaign_id, kind, title, body, game_time_seconds,
          status, audience, player_ids)
        VALUES (:id, :campaign, :kind, :title, :body, :time, :status, :audience,
          CAST(string_to_array(:players, ',') AS uuid[]))
        """;
    jdbc.sql(sql)
        .param("campaign", campaign)
        .param("id", id)
        .param("kind", draft.kind().name())
        .param("title", draft.title())
        .param("body", draft.body())
        .param("time", gameTime)
        .param("status", draft.status() == null ? null : draft.status().name())
        .param("audience", draft.audience().scope().name())
        .param("players", playerKeys(draft.audience()))
        .update();
  }

  static String playerKeys(JournalAudience audience) {
    return audience.players().stream().map(UUID::toString).collect(Collectors.joining(","));
  }

  static JournalAudience audience(ResultSet row) throws SQLException {
    return new JournalAudience(
        Scope.valueOf(row.getString("audience")),
        Arrays.asList((UUID[]) row.getArray("player_ids").getArray()));
  }

  private Dm entry(ResultSet row, int index) throws SQLException {
    String status = row.getString("status");
    return new Dm(
        row.getObject("id", UUID.class),
        Kind.valueOf(row.getString("kind")),
        row.getString("title"),
        row.getString("body"),
        row.getLong("game_time_seconds"),
        status == null ? null : Status.valueOf(status),
        row.getObject("created_at", OffsetDateTime.class),
        row.getLong("seq"),
        audience(row));
  }

  public record Position(long gameTime, long sequence) {}
}
