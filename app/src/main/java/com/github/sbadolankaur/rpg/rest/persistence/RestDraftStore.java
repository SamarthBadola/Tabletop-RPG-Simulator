package com.github.sbadolankaur.rpg.rest.persistence;

import com.github.sbadolankaur.rpg.campaign.application.RestPlanningLifecycle;
import com.github.sbadolankaur.rpg.rest.application.RestInput;
import com.github.sbadolankaur.rpg.rest.application.RestInput.PlayerPlan;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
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
  public List<UUID> discardPlanning(UUID campaign) {
    return jdbc.sql("DELETE FROM live_rest_plan WHERE campaign_id = ? RETURNING body::text")
        .param(campaign)
        .query((row, index) -> json.readValue(row.getString(1), Draft.class))
        .optional()
        .map(Draft::owners)
        .orElse(List.of());
  }

  public record Draft(UUID id, RestInput input, Map<UUID, Invite> invites) {
    public Draft {
      invites = Map.copyOf(invites);
    }

    public List<UUID> owners() {
      return invites.values().stream().map(Invite::owner).distinct().toList();
    }
  }

  public record Invite(UUID owner, PlayerPlan plan) {}
}
