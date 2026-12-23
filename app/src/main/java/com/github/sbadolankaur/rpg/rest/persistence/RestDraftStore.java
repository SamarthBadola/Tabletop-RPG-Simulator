package com.github.sbadolankaur.rpg.rest.persistence;

import com.github.sbadolankaur.rpg.campaign.application.PlayerRestView.Result;
import com.github.sbadolankaur.rpg.campaign.application.RestPlanningLifecycle;
import com.github.sbadolankaur.rpg.engine.dice.ReplayingRandomSource.Draw;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.LiveRoll;
import com.github.sbadolankaur.rpg.rest.application.RestInput;
import com.github.sbadolankaur.rpg.rest.application.RestInput.PlayerPlan;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class RestDraftStore implements RestPlanningLifecycle {
  private final JdbcClient jdbc;
  private final JsonMapper json;

  RestDraftStore(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  public Optional<Draft> read(UUID campaign) {
    return jdbc.sql("SELECT body::text FROM live_rest_plan WHERE campaign_id = ?")
        .param(campaign)
        .query((row, index) -> json.readValue(row.getString(1), Draft.class))
        .optional();
  }

  public boolean stillOwnedBy(UUID campaign, UUID character, UUID owner) {
    return jdbc.sql(
            """
        SELECT EXISTS (
          SELECT 1 FROM player_character c JOIN campaign_member m
            ON m.campaign_id = c.campaign_id AND m.user_id = c.owner_id
          WHERE c.campaign_id = ? AND c.id = ? AND c.owner_id = ? AND m.role = 'PLAYER'
        )
        """)
        .params(campaign, character, owner)
        .query(Boolean.class)
        .single();
  }

  public void save(UUID campaign, Draft draft) {
    jdbc.sql(
            """
        INSERT INTO live_rest_plan (campaign_id, body) VALUES (?, CAST(? AS jsonb))
        ON CONFLICT (campaign_id) DO UPDATE SET body = EXCLUDED.body
        """)
        .params(campaign, json.writeValueAsString(draft))
        .update();
  }

  @Override
  public boolean resolving(UUID campaign) {
    return jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM live_rest_plan WHERE campaign_id = ? AND execution IS NOT NULL)")
        .param(campaign)
        .query(Boolean.class)
        .single();
  }

  public Optional<Execution> execution(UUID campaign) {
    return jdbc.sql(
            "SELECT execution::text FROM live_rest_plan WHERE campaign_id = ? AND execution IS NOT NULL")
        .param(campaign)
        .query((row, index) -> json.readValue(row.getString(1), Execution.class))
        .optional();
  }

  public void saveExecution(UUID campaign, Execution execution) {
    if (jdbc.sql("UPDATE live_rest_plan SET execution = CAST(? AS jsonb) WHERE campaign_id = ?")
            .params(json.writeValueAsString(execution), campaign)
            .update()
        != 1) throw new IllegalStateException("Committed rest is missing");
  }

  public void saveResult(UUID campaign, Result result) {
    jdbc.sql(
            """
        INSERT INTO player_rest_result (campaign_id, character_id, body) VALUES (?, ?, CAST(? AS jsonb))
        ON CONFLICT (campaign_id, character_id) DO UPDATE SET body = EXCLUDED.body
        """)
        .params(campaign, result.character(), json.writeValueAsString(result))
        .update();
  }

  public List<Result> results(UUID campaign, UUID owner) {
    return jdbc.sql(
            """
        SELECT r.body::text FROM player_rest_result r
        JOIN player_character p ON p.id = r.character_id AND p.campaign_id = r.campaign_id
        WHERE r.campaign_id = ? AND p.owner_id = ?
        ORDER BY p.name, p.id
        """)
        .params(campaign, owner)
        .query((row, index) -> json.readValue(row.getString(1), Result.class))
        .list();
  }

  public void complete(UUID campaign) {
    jdbc.sql("DELETE FROM live_rest_plan WHERE campaign_id = ?").param(campaign).update();
  }

  @Override
  public List<UUID> discardPlanning(UUID campaign) {
    return jdbc.sql(
            "DELETE FROM live_rest_plan WHERE campaign_id = ? AND execution IS NULL RETURNING body::text")
        .param(campaign)
        .query((row, index) -> json.readValue(row.getString(1), Draft.class))
        .optional()
        .map(Draft::owners)
        .orElse(List.of());
  }

  public record Draft(
      UUID id,
      RestInput input,
      Map<UUID, Invite> invites,
      com.github.sbadolankaur.rpg.engine.rest.RestResolver.Kind benefit) {
    public Draft {
      invites = Map.copyOf(invites);
    }

    public List<UUID> owners() {
      return invites.values().stream().map(Invite::owner).distinct().toList();
    }
  }

  public record Invite(UUID owner, PlayerPlan plan) {}

  public record Pending(UUID id, LiveRoll roll) {}

  public record Execution(
      UUID restId,
      RestInput input,
      JsonNode prepared,
      List<Draw> draws,
      Map<UUID, List<Boolean>> choices,
      Pending pending) {
    public Execution {
      draws = List.copyOf(draws);
      choices = Map.copyOf(choices);
    }
  }
}
