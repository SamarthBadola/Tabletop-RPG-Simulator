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
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore.MapPlacement;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.TrapMovement;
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
  private final EncounterStore encounters;
  private final EncounterCommands encounterCommands;
  private final com.github.sbadolankaur.rpg.campaign.persistence.CampaignStore members;

  SceneHazards(
      Campaigns campaigns,
      CampaignCommands commands,
      PlayStore scenes,
      ReactionStore reactions,
      HazardStore hazards,
      BattleMapStore maps,
      CombatRoster roster,
      Characters characters,
      EncounterStore encounters,
      EncounterCommands encounterCommands,
      com.github.sbadolankaur.rpg.campaign.persistence.CampaignStore members) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.scenes = scenes;
    this.reactions = reactions;
    this.hazards = hazards;
    this.maps = maps;
    this.roster = roster;
    this.characters = characters;
    this.encounters = encounters;
    this.encounterCommands = encounterCommands;
    this.members = members;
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
    var moving =
        hazards.sceneTraps(campaign, scene).stream()
            .filter(trap -> trap.progress().encounterId() == null && !trap.progress().finished())
            .map(HazardStore.Trap::id)
            .collect(java.util.stream.Collectors.toSet());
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
                      placements.get(instance.id()),
                      moving.contains(instance.id()));
                })
            .toList();
    return new Panel(choices, placed, maps.list(campaign));
  }

  @Override
  public List<Visible> visible(UUID campaign, UUID scene, ContentSet content) {
    return hazards.forVisibleScene(campaign, scene).stream()
        .flatMap(
            instance ->
                content.find("hazard", instance.definitionKey()).stream()
                    .filter(
                        definition ->
                            !definition.fields().containsKey("move")
                                || instance.state() == HazardState.DETECTED))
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

  @Override
  public TrapBoard visibleTraps(UUID campaign, UUID scene, UUID actor) {
    campaigns.requireMember(campaign, actor);
    if (scenes
        .currentScene(campaign, false)
        .filter(location -> location.id().equals(scene))
        .isEmpty()) return null;
    var encounter =
        encounters.list(campaign).stream()
            .filter(table -> table.phase() == EncounterState.Phase.ACTIVE && table.mapId() != null)
            .findFirst()
            .orElse(null);
    if (encounter == null
        || hazards.traps(campaign, scene, encounter.id()).stream()
            .noneMatch(
                trap -> !trap.progress().finished() && trap.mapId().equals(encounter.mapId())))
      return null;
    var dm = members.dungeonMaster(campaign).orElseThrow();
    // Light from other creatures affects visibility. Return only this reader's observed trap data.
    var context = encounterCommands.mapContext(campaign, encounter.id(), dm);
    var owned =
        characters.list(campaign, actor).stream()
            .map(character -> character.id())
            .collect(java.util.stream.Collectors.toSet());
    var viewers =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(entry -> entry.character() != null && owned.contains(entry.character()))
            .filter(entry -> entry.position() != null)
            .map(entry -> context.creature(entry.id()))
            .filter(creature -> creature.vitals().health().current() > 0)
            .toList();
    if (viewers.isEmpty()) return null;
    var sight = context.sight();
    var visible =
        MappedEncounters.trapTokens(context).stream()
            .filter(trap -> visible(viewers, sight, trap))
            .map(trap -> new VisibleTrap(trap.name(), trap.position(), trap.span()))
            .toList();
    if (visible.isEmpty()) return null;
    var grid = maps.find(campaign, encounter.mapId()).orElseThrow();
    return new TrapBoard(grid.columns(), grid.rows(), grid.squareSizePx(), visible);
  }

  private static boolean visible(
      List<CombatRoster.Creature> viewers, MappedSight sight, MappedEncounters.TrapToken trap) {
    var anchor = trap.position();
    for (int row = anchor.row(); row < anchor.row() + trap.span(); row++)
      for (int column = anchor.column(); column < anchor.column() + trap.span(); column++) {
        var square = new Cell(column, row);
        if (viewers.stream().anyMatch(viewer -> sight.canSeeSquare(viewer, square))) return true;
      }
    return false;
  }

  public Reply place(
      UUID campaign,
      UUID scene,
      UUID actor,
      Envelope envelope,
      String key,
      UUID map,
      List<Cell> triggerCells,
      List<Cell> areaCells,
      Cell originCell,
      Cell directionCell) {
    var placement =
        new Placement(scene, key, map, triggerCells, areaCells, originCell, directionCell);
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
                  TriggerKind.valueOf(SpellDefinition.text(definition.fields(), "trigger")),
                  SpellDefinition.object(definition.fields().get("move")));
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
          if (mapped.originCell() != null) {
            details.put("originCell", mapped.originCell());
            details.put("directionCell", mapped.directionCell());
          }
          return Change.at(clock, "HazardPlaced", Audience.DM, details, details);
        });
  }

  private MapPlacement checked(
      UUID campaign, Placement placement, TriggerKind trigger, Map<?, ?> move) {
    if (move.isEmpty()) {
      if (placement.originCell() != null)
        throw CombatSpellcasting.invalid("originCell", "INCORRECT");
      if (placement.directionCell() != null)
        throw CombatSpellcasting.invalid("directionCell", "INCORRECT");
    } else if (placement.mapId() == null) {
      throw CombatSpellcasting.invalid("mapId", "INCORRECT");
    }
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
    if (!move.isEmpty()) {
      int span = ((Number) move.get("sizeFt")).intValue() / DistanceMetric.FEET_PER_SQUARE;
      if (placement.originCell() == null
          || !TrapMovement.fits(placement.originCell(), span, grid.columns(), grid.rows()))
        throw CombatSpellcasting.invalid("originCell", "INCORRECT");
      if (placement.directionCell() == null || !grid.contains(placement.directionCell()))
        throw CombatSpellcasting.invalid("directionCell", "INCORRECT");
      try {
        TrapMovement.direction(placement.originCell(), placement.directionCell());
      } catch (IllegalArgumentException invalid) {
        throw CombatSpellcasting.invalid("directionCell", "INCORRECT");
      }
    }
    return new MapPlacement(
        grid.id(),
        grid.name(),
        placement.triggerCells(),
        placement.areaCells().isEmpty() ? placement.triggerCells() : placement.areaCells(),
        placement.originCell(),
        placement.directionCell());
  }

  public Reply endTrap(UUID campaign, UUID scene, UUID actor, Envelope envelope, UUID hazardId) {
    if (hazardId == null) throw CombatSpellcasting.invalid("hazardId", "REQUIRED");
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SCENE_TRAP_END,
        new TrapEnd(scene, hazardId),
        clock -> {
          requireScene(campaign, scene);
          if (reactions.campaignHasWindow(campaign))
            throw new CampaignException(Code.REACTION_PENDING);
          var running =
              hazards.sceneTraps(campaign, scene).stream()
                  .filter(trap -> trap.id().equals(hazardId) && !trap.progress().finished())
                  .findFirst()
                  .orElseThrow(() -> CombatSpellcasting.invalid("hazardId", "INCORRECT"));
          if (running.progress().encounterId() != null
              && encounters
                  .find(campaign, running.progress().encounterId(), false)
                  .filter(table -> table.phase() != EncounterState.Phase.FINISHED)
                  .isPresent()) throw new CampaignException(Code.ENCOUNTER_ACTIVE);
          var progress = running.progress();
          hazards.saveTrap(
              running.update(progress.moved(progress.position(), progress.lastTurn(), true)));
          var data =
              Map.of("hazardId", hazardId, "sceneId", scene, "position", progress.position());
          return Change.at(clock, "TrapEnded", Audience.DM, data, data);
        });
  }

  private record TrapEnd(UUID sceneId, UUID hazardId) {}

  private void requireScene(UUID campaign, UUID scene) {
    if (scenes.scene(campaign, scene).isEmpty()) throw new CampaignException(Code.NOT_FOUND);
  }

  private record Placement(
      UUID sceneId,
      String hazardKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID mapId,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Cell> triggerCells,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Cell> areaCells,
      @JsonInclude(JsonInclude.Include.NON_NULL) Cell originCell,
      @JsonInclude(JsonInclude.Include.NON_NULL) Cell directionCell) {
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
      MapPlacement placement,
      boolean moving) {}
}
