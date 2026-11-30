package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.persistence.PlayStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore;
import com.github.sbadolankaur.rpg.engine.hazard.HazardInstance;
import com.github.sbadolankaur.rpg.engine.hazard.HazardState;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SceneHazards {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final PlayStore scenes;
  private final ReactionStore reactions;
  private final HazardStore hazards;
  private final CombatRoster roster;

  SceneHazards(
      Campaigns campaigns,
      CampaignCommands commands,
      PlayStore scenes,
      ReactionStore reactions,
      HazardStore hazards,
      CombatRoster roster) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.scenes = scenes;
    this.reactions = reactions;
    this.hazards = hazards;
    this.roster = roster;
  }

  @Transactional(readOnly = true)
  public Panel panel(UUID campaign, UUID scene, UUID actor) {
    campaigns.requireDm(campaign, actor);
    requireScene(campaign, scene);
    var content = roster.content(campaign, actor);
    var choices =
        content.index().values().stream()
            .filter(def -> "hazard".equals(def.kind()))
            .map(def -> new Choice(def.key(), def.name()))
            .sorted(Comparator.comparing(Choice::name).thenComparing(Choice::key))
            .toList();
    var placed =
        hazards.forScene(campaign, scene).stream()
            .map(
                instance ->
                    new Row(
                        instance.id(),
                        content
                            .find("hazard", instance.definitionKey())
                            .map(def -> def.name())
                            .orElse(instance.definitionKey()),
                        instance.state()))
            .toList();
    return new Panel(choices, placed);
  }

  public Reply place(UUID campaign, UUID scene, UUID actor, Envelope envelope, String key) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SCENE_HAZARD_PLACE,
        new Placement(scene, key),
        clock -> {
          requireScene(campaign, scene);
          if (reactions.forScene(campaign, scene).isPresent())
            throw new CampaignException(Code.REACTION_PENDING);
          if (key == null) throw CombatSpellcasting.invalid("hazardKey", "REQUIRED");
          var definition =
              roster
                  .content(campaign, actor)
                  .find("hazard", key)
                  .orElseThrow(() -> CombatSpellcasting.invalid("hazardKey", "UNKNOWN_VALUE"));
          boolean hidden = !"visible".equals(definition.fields().get("visibility"));
          var instance = HazardInstance.place(ServerIds.at(Instant.now()), key, hidden);
          hazards.insert(scene, instance);
          var data =
              Map.of(
                  "sceneId",
                  scene,
                  "hazardId",
                  instance.id(),
                  "hazardKey",
                  key,
                  "state",
                  instance.state());
          return Change.at(clock, "HazardPlaced", Audience.DM, data, data);
        });
  }

  private void requireScene(UUID campaign, UUID scene) {
    if (scenes.scene(campaign, scene).isEmpty()) throw new CampaignException(Code.NOT_FOUND);
  }

  private record Placement(UUID sceneId, String hazardKey) {}

  public record Panel(List<Choice> choices, List<Row> placed) {}

  public record Choice(String key, String name) {}

  public record Row(UUID id, String name, HazardState state) {}
}
