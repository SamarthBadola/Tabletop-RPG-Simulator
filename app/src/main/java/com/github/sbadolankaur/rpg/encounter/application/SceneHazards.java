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
import com.github.sbadolankaur.rpg.campaign.application.SceneHazardVisibility;
import com.github.sbadolankaur.rpg.campaign.persistence.PlayStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.character.application.Characters;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.hazard.HazardInstance;
import com.github.sbadolankaur.rpg.engine.hazard.HazardState;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SceneHazards implements SceneHazardVisibility {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final PlayStore scenes;
  private final ReactionStore reactions;
  private final HazardStore hazards;
  private final CombatRoster roster;
  private final Characters characters;

  SceneHazards(
      Campaigns campaigns,
      CampaignCommands commands,
      PlayStore scenes,
      ReactionStore reactions,
      HazardStore hazards,
      CombatRoster roster,
      Characters characters) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.scenes = scenes;
    this.reactions = reactions;
    this.hazards = hazards;
    this.roster = roster;
    this.characters = characters;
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
    var observers = characters.list(campaign, actor);
    var placed =
        hazards.forScene(campaign, scene).stream()
            .map(
                instance -> {
                  var definition = content.find("hazard", instance.definitionKey()).orElse(null);
                  var detection =
                      definition == null
                          ? null
                          : HazardInteractions.check(definition.fields(), "detection");
                  var suggestions =
                      instance.state() != HazardState.HIDDEN || detection == null
                          ? List.<String>of()
                          : observers.stream()
                              .filter(character -> character.currentHp() > 0)
                              .filter(
                                  character ->
                                      10
                                              + character
                                                  .skills()
                                                  .getOrDefault(
                                                      "perception",
                                                      character
                                                          .abilities()
                                                          .get(Ability.WIS)
                                                          .modifier())
                                              - (character.exhaustion() > 0
                                                      || character.conditions().stream()
                                                          .anyMatch(
                                                              condition ->
                                                                  condition
                                                                      .key()
                                                                      .equals("srd-5.1:poisoned"))
                                                  ? 5
                                                  : 0)
                                          >= detection.dc())
                              .map(character -> character.name())
                              .toList();
                  return new Row(
                      instance.id(),
                      definition == null ? instance.definitionKey() : definition.name(),
                      instance.state(),
                      suggestions);
                })
            .toList();
    return new Panel(choices, placed);
  }

  @Override
  public List<Visible> visible(UUID campaign, UUID scene, ContentSet content) {
    return hazards.forScene(campaign, scene).stream()
        .filter(instance -> instance.state() != HazardState.HIDDEN)
        .flatMap(instance -> content.find("hazard", instance.definitionKey()).stream())
        .map(
            definition -> {
              var fields = definition.fields();
              var area = SpellDefinition.object(fields.get("area"));
              String size = area.get("size") == null ? "" : area.get("size") + " ft. ";
              return new Visible(
                  definition.name(),
                  SpellDefinition.text(fields, "text"),
                  size + SpellDefinition.text(area, "shape"));
            })
        .toList();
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

  public record Row(UUID id, String name, HazardState state, List<String> passiveSuggestions) {}
}
