package com.github.sbadolankaur.rpg.campaign.persistence;

import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Prompt;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class ReactionStore {
  private static final String COLUMNS =
      "id, campaign_id, encounter_id, opened_by_action_id, offers, continuation, version, created_at, scene_id";
  private final JdbcClient jdbc;
  private final JsonMapper json;

  private final EncounterNotifier notifier;

  public ReactionStore(JdbcClient jdbc, JsonMapper json, EncounterNotifier notifier) {
    this.jdbc = jdbc;
    this.json = json;
    this.notifier = notifier;
  }

  public java.util.List<Window> openWindows(UUID campaign) {
    return jdbc.sql(
            "SELECT "
                + COLUMNS
                + " FROM pending_reaction WHERE campaign_id = ? ORDER BY created_at, id")
        .param(campaign)
        .query(this::window)
        .list();
  }

  public Optional<UUID> owner(UUID campaign, UUID encounter, UUID decider) {
    if (encounter == null) {
      return jdbc.sql(
              """
          SELECT owner_id FROM player_character WHERE campaign_id = ? AND id = ? AND owner_id IS NOT NULL
          """)
          .params(campaign, decider)
          .query(UUID.class)
          .optional();
    }
    return jdbc.sql(
            """
        SELECT CASE WHEN c.character_id IS NULL THEN c.controller_user_id ELSE pc.owner_id END
        FROM combatant c JOIN encounter e ON e.id = c.encounter_id
        LEFT JOIN player_character pc ON pc.id = c.character_id AND pc.campaign_id = e.campaign_id
        WHERE e.campaign_id = ? AND e.id = ? AND c.id = ?
          AND CASE WHEN c.character_id IS NULL THEN c.controller_user_id ELSE pc.owner_id END IS NOT NULL
        """)
        .params(campaign, encounter, decider)
        .query(UUID.class)
        .optional();
  }

  private void signal(Window window) {
    owner(window.campaign(), window.encounter(), window.prompt().decider())
        .ifPresent(
            user ->
                notifier.changed(
                    EncounterNotifier.Scope.CAMPAIGN, window.campaign(), "PLAYERS", user));
  }

  public Optional<Window> forEncounter(UUID campaign, UUID encounter) {
    return jdbc.sql(
            "SELECT "
                + COLUMNS
                + " FROM pending_reaction WHERE campaign_id = ? AND encounter_id = ?")
        .params(campaign, encounter)
        .query(this::window)
        .optional();
  }

  public Optional<Window> findEncounterWindow(UUID campaign, UUID id) {
    return jdbc.sql(
            "SELECT "
                + COLUMNS
                + " FROM pending_reaction WHERE campaign_id = ? AND id = ? AND encounter_id IS NOT NULL")
        .params(campaign, id)
        .query(this::window)
        .optional();
  }

  public Optional<Window> forScene(UUID campaign, UUID scene) {
    return jdbc.sql(
            "SELECT " + COLUMNS + " FROM pending_reaction WHERE campaign_id = ? AND scene_id = ?")
        .params(campaign, scene)
        .query(this::window)
        .optional();
  }

  public Optional<Window> findSceneWindow(UUID campaign, UUID id) {
    return jdbc.sql(
            "SELECT "
                + COLUMNS
                + " FROM pending_reaction WHERE campaign_id = ? AND id = ? AND scene_id IS NOT NULL")
        .params(campaign, id)
        .query(this::window)
        .optional();
  }

  public boolean campaignHasWindow(UUID campaign) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM pending_reaction WHERE campaign_id = ?)")
        .param(campaign)
        .query(Boolean.class)
        .single();
  }

  public boolean protectsCharacter(UUID campaign, UUID character) {
    return jdbc.sql(
            """
        SELECT EXISTS (
          SELECT 1 FROM pending_reaction r
          WHERE r.campaign_id = ? AND (
            (r.encounter_id IS NOT NULL AND EXISTS (
               SELECT 1 FROM combatant c WHERE c.encounter_id = r.encounter_id AND c.character_id = ?
            )) OR (r.scene_id IS NOT NULL AND jsonb_exists(r.continuation->'subjectIds', ?))
          )
        )
        """)
        .params(campaign, character, character.toString())
        .query(Boolean.class)
        .single();
  }

  public void open(Window window) {
    jdbc.sql(
            """
        INSERT INTO pending_reaction
          (id, campaign_id, encounter_id, scene_id, opened_by_action_id, point, depth, offers,
           continuation, version, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?)
        """)
        .params(
            window.id(),
            window.campaign(),
            window.encounter(),
            window.scene(),
            window.openedBy(),
            window.prompt().point().name(),
            window.prompt().frames().size(),
            json.writeValueAsString(window.prompt()),
            window.continuation().toString(),
            window.version(),
            window.createdAt())
        .update();
    signal(window);
  }

  public void advance(Window previous, Window next) {
    requireUpdated(
        jdbc.sql(
                """
        UPDATE pending_reaction
        SET point = ?, depth = ?, offers = CAST(? AS jsonb), continuation = CAST(? AS jsonb), version = ?
        WHERE id = ? AND version = ?
        """)
            .params(
                next.prompt().point().name(),
                next.prompt().frames().size(),
                json.writeValueAsString(next.prompt()),
                next.continuation().toString(),
                next.version(),
                previous.id(),
                previous.version())
            .update());
    signal(previous);
    if (!previous.prompt().decider().equals(next.prompt().decider())) signal(next);
  }

  public void close(Window window) {
    requireUpdated(
        jdbc.sql("DELETE FROM pending_reaction WHERE id = ? AND version = ?")
            .params(window.id(), window.version())
            .update());
    signal(window);
  }

  private static void requireUpdated(int rows) {
    if (rows != 1)
      throw new IllegalStateException("Reaction window changed while its owner was locked");
  }

  private Window window(ResultSet row, int index) throws SQLException {
    return new Window(
        row.getObject(1, UUID.class),
        row.getObject(2, UUID.class),
        row.getObject(3, UUID.class),
        row.getObject(4, UUID.class),
        json.readValue(row.getString(5), Prompt.class),
        json.readTree(row.getString(6)),
        row.getLong(7),
        row.getObject(8, OffsetDateTime.class),
        row.getObject(9, UUID.class));
  }

  public record Window(
      UUID id,
      UUID campaign,
      UUID encounter,
      UUID openedBy,
      Prompt prompt,
      JsonNode continuation,
      long version,
      OffsetDateTime createdAt,
      UUID scene) {
    public Window(
        UUID id,
        UUID campaign,
        UUID encounter,
        UUID openedBy,
        Prompt prompt,
        JsonNode continuation,
        long version,
        OffsetDateTime createdAt) {
      this(id, campaign, encounter, openedBy, prompt, continuation, version, createdAt, null);
    }
  }
}
