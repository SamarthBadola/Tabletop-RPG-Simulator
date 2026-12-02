package com.github.sbadolankaur.rpg.encounter.application;

import com.fasterxml.jackson.annotation.JsonInclude;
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
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore.Grid;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore.MapPlacement;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.hazard.HazardInstance;
import com.github.sbadolankaur.rpg.engine.hazard.HazardState;
import com.github.sbadolankaur.rpg.engine.hazard.TriggerKind;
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
  public static final int MAX_PLACEMENT_CELLS = 1000;
  private static final Comparator<Cell> CELL_ORDER =
      Comparator.comparingInt(Cell::row).thenComparingInt(Cell::column);
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final PlayStore scenes;
  private final ReactionStore reactions;
  private final HazardStore hazards;
  private final BattleMapStore maps;
  private final CombatRoster roster;
  private final Characters characters;

  SceneHazards(
      Campaigns campaigns,
      CampaignCommands commands,
      PlayStore scenes,
      ReactionStore reactions,
      HazardStore hazards,
      BattleMapStore maps,
      CombatRoster roster,
      Characters characters) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.scenes = scenes;
    this.reactions = reactions;
    this.hazards = hazards;
    this.maps = maps;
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
    var placements = hazards.placementsForScene(campaign, scene);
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
                      suggestions,
                      placements.get(instance.id()));
                })
            .toList();
    return new Panel(choices, placed, maps.list(campaign));
  }

  @Override
  public List<Visible> visible(UUID campaign, UUID scene, ContentSet content) {
    return hazards.forVisibleScene(campaign, scene).stream()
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

  public Reply place(
      UUID campaign,
      UUID scene,
      UUID actor,
      Envelope envelope,
      String key,
      UUID map,
      List<Cell> triggerCells,
      List<Cell> areaCells) {
    var placement = new Placement(scene, key, map, triggerCells, areaCells);
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SCENE_HAZARD_PLACE,
        placement,
        clock -> {
          requireScene(campaign, scene);
          if (reactions.forScene(campaign, scene).isPresent()
              || placement.mapId() != null && reactions.campaignHasWindow(campaign))
            throw new CampaignException(Code.REACTION_PENDING);
          if (key == null) throw CombatSpellcasting.invalid("hazardKey", "REQUIRED");
          var definition =
              roster
                  .content(campaign, actor)
                  .find("hazard", key)
                  .orElseThrow(() -> CombatSpellcasting.invalid("hazardKey", "UNKNOWN_VALUE"));
          boolean hidden = !"visible".equals(definition.fields().get("visibility"));
          var mapped =
              checked(
                  campaign,
                  placement,
                  TriggerKind.valueOf(SpellDefinition.text(definition.fields(), "trigger")));
          var instance = HazardInstance.place(ServerIds.at(Instant.now()), key, hidden);
          hazards.insert(scene, instance, mapped);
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
          if (mapped == null) return Change.at(clock, "HazardPlaced", Audience.DM, data, data);
          var details = new java.util.LinkedHashMap<String, Object>(data);
          details.put("mapId", mapped.mapId());
          details.put("triggerCells", mapped.triggerCells());
          details.put("areaCells", mapped.areaCells());
          return Change.at(clock, "HazardPlaced", Audience.DM, details, details);
        });
  }

  private MapPlacement checked(UUID campaign, Placement placement, TriggerKind trigger) {
    if (placement.mapId() == null) {
      if (!placement.triggerCells().isEmpty())
        throw CombatSpellcasting.invalid("triggerCells", "INCORRECT");
      if (!placement.areaCells().isEmpty())
        throw CombatSpellcasting.invalid("areaCells", "INCORRECT");
      return null;
    }
    var grid =
        maps.find(campaign, placement.mapId())
            .orElseThrow(() -> CombatSpellcasting.invalid("mapId", "INCORRECT"));
    boolean step = trigger == TriggerKind.STEP_ON || trigger == TriggerKind.ENTER_AREA;
    if (step && placement.triggerCells().isEmpty())
      throw CombatSpellcasting.invalid("triggerCells", "REQUIRED");
    if (!step && !placement.triggerCells().isEmpty())
      throw CombatSpellcasting.invalid("triggerCells", "INCORRECT");
    if (trigger == TriggerKind.START_TURN_IN_AREA && placement.areaCells().isEmpty())
      throw CombatSpellcasting.invalid("areaCells", "REQUIRED");
    if (placement.triggerCells().stream().anyMatch(cell -> !grid.contains(cell)))
      throw CombatSpellcasting.invalid("triggerCells", "INCORRECT");
    if (placement.areaCells().stream().anyMatch(cell -> !grid.contains(cell)))
      throw CombatSpellcasting.invalid("areaCells", "INCORRECT");
    return new MapPlacement(
        grid.id(),
        grid.name(),
        placement.triggerCells(),
        placement.areaCells().isEmpty() ? placement.triggerCells() : placement.areaCells());
  }

  private void requireScene(UUID campaign, UUID scene) {
    if (scenes.scene(campaign, scene).isEmpty()) throw new CampaignException(Code.NOT_FOUND);
  }

  private record Placement(
      UUID sceneId,
      String hazardKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID mapId,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Cell> triggerCells,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Cell> areaCells) {
    private Placement {
      triggerCells = ordered("triggerCells", triggerCells);
      areaCells = ordered("areaCells", areaCells);
    }

    private static List<Cell> ordered(String field, List<Cell> cells) {
      if (cells.size() > MAX_PLACEMENT_CELLS)
        throw CombatSpellcasting.invalid(field, "OUT_OF_RANGE");
      return cells.stream().distinct().sorted(CELL_ORDER).toList();
    }
  }

  public record Panel(List<Choice> choices, List<Row> placed, List<Grid> maps) {}

  public record Choice(String key, String name) {}

  public record Row(
      UUID id,
      String name,
      HazardState state,
      List<String> passiveSuggestions,
      MapPlacement placement) {}
}
