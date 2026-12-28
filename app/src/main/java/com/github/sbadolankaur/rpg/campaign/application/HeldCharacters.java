package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.persistence.CommandStore;
import com.github.sbadolankaur.rpg.platform.InstanceMac;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class HeldCharacters {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CommandStore clocks;
  private final JdbcClient jdbc;
  private final InstanceMac mac;

  HeldCharacters(
      Campaigns campaigns,
      CampaignCommands commands,
      CommandStore clocks,
      JdbcClient jdbc,
      InstanceMac mac) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.clocks = clocks;
    this.jdbc = jdbc;
    this.mac = mac;
  }

  public List<Held> list(UUID campaign, UUID dm) {
    campaigns.requireDm(campaign, dm);
    return jdbc.sql(
            """
        SELECT c.id, c.name, c.held_owner_username,
          COALESCE(string_agg(p.class_key, ', ' ORDER BY p.class_key), '') AS classes,
          COALESCE(sum(p.level), 0) AS level
        FROM player_character c LEFT JOIN pc_class p ON p.player_character_id = c.id
        WHERE c.campaign_id = ? AND c.held_owner_username IS NOT NULL
        GROUP BY c.id ORDER BY c.held_owner_username, c.name, c.id
        """)
        .param(campaign)
        .query(
            (row, index) ->
                new Held(
                    row.getObject("id", UUID.class),
                    row.getString("name"),
                    row.getString("held_owner_username"),
                    row.getString("classes"),
                    row.getInt("level")))
        .list();
  }

  public void discard(
      UUID campaign, UUID dm, Envelope envelope, UUID character, String confirmName) {
    commands.run(
        campaign,
        dm,
        envelope,
        CampaignCommands.Kind.HELD_DISCARD,
        new Discard(character, confirmName),
        clock -> {
          if (jdbc.sql(
                  """
              SELECT EXISTS (SELECT 1 FROM encounter WHERE campaign_id = ? AND state IN ('INITIATIVE', 'ACTIVE'))
              """)
              .param(campaign)
              .query(Boolean.class)
              .single()) throw new CampaignException(Code.ENCOUNTER_ACTIVE);
          String name =
              jdbc.sql(
                      """
              SELECT name FROM player_character
              WHERE campaign_id = ? AND id = ? AND held_owner_username IS NOT NULL
              """)
                  .params(campaign, character)
                  .query(String.class)
                  .optional()
                  .orElseThrow(
                      () -> new CampaignException(new FieldError("characterId", "NOT_HELD")));
          if (confirmName == null || confirmName.isBlank())
            throw new CampaignException(new FieldError("confirmName", "REQUIRED"));
          if (!name.equals(confirmName))
            throw new CampaignException(new FieldError("confirmName", "INCORRECT"));
          jdbc.sql("DELETE FROM player_character WHERE campaign_id = ? AND id = ?")
              .params(campaign, character)
              .update();
          var data = Map.of("characterId", character, "name", name);
          return Change.at(clock, "HeldCharacterDiscarded", Audience.DM, data, data);
        });
  }

  void lockForJoin(UUID campaign) {
    clocks.clock(campaign, true);
  }

  void handOver(UUID campaign, UUID player) {
    var characters =
        jdbc.sql(
                """
        UPDATE player_character c SET owner_id = u.id, held_owner_username = NULL
        FROM app_user u WHERE c.campaign_id = ? AND u.id = ? AND c.held_owner_username = u.username
        RETURNING c.id
        """)
            .params(campaign, player)
            .query(UUID.class)
            .list();
    if (characters.isEmpty()) return;
    var clock = clocks.clock(campaign, true);
    UUID action = commands.newActionId();
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    clocks.saveAction(
        campaign,
        action,
        player,
        mac.sign("held-handover", action.toString()),
        "HELD_HANDOVER",
        "{}",
        "{}",
        now);
    clocks.addEvent(
        campaign,
        clocks.nextEventSequence(campaign),
        action,
        "HeldCharactersHandedOver",
        clock.gameSeconds(),
        "DM",
        "{}",
        now);
    clocks.updateClock(
        campaign, clock.gameSeconds(), clock.gameSeconds(), Math.incrementExact(clock.version()));
  }

  public record Held(UUID id, String name, String username, String classes, int level) {}

  private record Discard(UUID characterId, String confirmName) {}
}
