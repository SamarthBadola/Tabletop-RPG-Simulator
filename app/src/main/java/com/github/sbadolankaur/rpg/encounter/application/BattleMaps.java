package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.persistence.PlayStore;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore.Fog;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore.Grid;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore.Mark;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore.Structure;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.CostGrid;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BattleMaps {
  public static final int BLANK_SQUARE_SIZE_PX = 32;
  private static final Comparator<Cell> ROW_ORDER =
      Comparator.comparingInt(Cell::row).thenComparingInt(Cell::column);
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final BattleMapStore maps;
  private final PlayStore scenes;

  BattleMaps(
      Campaigns campaigns, CampaignCommands commands, BattleMapStore maps, PlayStore scenes) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.maps = maps;
    this.scenes = scenes;
  }

  public record BlankGrid(String name, Integer columns, Integer rows) {
    public BlankGrid {
      if (name == null || name.isBlank()) throw invalid("name", "REQUIRED");
      name = name.strip();
      if (name.codePointCount(0, name.length()) > 80) throw invalid("name", "OUT_OF_RANGE");
      dimension("columns", columns);
      dimension("rows", rows);
    }

    private static void dimension(String field, Integer size) {
      if (size == null) throw invalid(field, "REQUIRED");
      if (size < 1 || size > CostGrid.MAX_SIDE) throw invalid(field, "OUT_OF_RANGE");
    }
  }

  public record Squares(
      List<Cell> erase,
      List<Cell> obstacle,
      List<Cell> difficult,
      Cell structureCell,
      Structure structure,
      Boolean hidden,
      Cell fogCell,
      Fog fog) {
    public Squares {
      int structureCount = structureCell == null ? 0 : 1;
      if (erase.size() + obstacle.size() + difficult.size() + structureCount
          > CostGrid.MAX_SIDE * CostGrid.MAX_SIDE) throw invalid("squares", "OUT_OF_RANGE");
      if (structureCell == null && structure != null) throw invalid("structureCell", "REQUIRED");
      if (structureCell != null && structure == null) throw invalid("structure", "REQUIRED");
      if (fogCell == null && fog != null) throw invalid("fogCell", "REQUIRED");
      if (fogCell != null && fog == null) throw invalid("fog", "REQUIRED");
      if (hidden != null && (structure == null || !structure.door()))
        throw invalid("hidden", "INCORRECT");
      erase = ordered(erase);
      obstacle = ordered(obstacle);
      difficult = ordered(difficult);
    }

    private static List<Cell> ordered(List<Cell> cells) {
      return cells.stream().distinct().sorted(ROW_ORDER).toList();
    }
  }

  public record View(Grid grid, List<Mark> markings) {}

  public Reply create(UUID campaign, UUID actor, Envelope envelope, BlankGrid grid) {
    return commands.run(
        campaign,
        actor,
        envelope,
        CampaignCommands.Kind.MAP_CREATE,
        grid,
        clock -> {
          UUID id = ServerIds.at(Instant.now());
          maps.create(campaign, id, grid.name(), grid.columns(), grid.rows(), BLANK_SQUARE_SIZE_PX);
          return CampaignCommands.Change.unchanged(
              clock,
              Map.of(
                  "mapId", id, "state", "ready", "columns", grid.columns(), "rows", grid.rows()));
        });
  }

  public Reply squares(UUID campaign, UUID actor, Envelope envelope, UUID map, Squares squares) {
    return commands.run(
        campaign,
        actor,
        envelope,
        CampaignCommands.Kind.MAP_SQUARES,
        Map.of("mapId", map, "squares", squares),
        clock -> {
          var grid = require(campaign, map);
          check(grid, "erase", squares.erase());
          check(grid, "obstacle", squares.obstacle());
          check(grid, "difficult", squares.difficult());
          if (squares.structureCell() != null && !grid.contains(squares.structureCell()))
            throw invalid("structureCell", "OUT_OF_RANGE");
          if (squares.fogCell() != null && !grid.contains(squares.fogCell()))
            throw invalid("fogCell", "OUT_OF_RANGE");
          if (maps.hasTrigger(map, squares.obstacle())) throw invalid("obstacle", "INCORRECT");
          if (squares.structure() != null
              && squares.structure().blocksMovement()
              && maps.hasTrigger(map, List.of(squares.structureCell())))
            throw invalid("structureCell", "INCORRECT");
          maps.mark(map, squares.erase(), squares.obstacle(), squares.difficult());
          if (squares.structure() != null)
            maps.structure(map, squares.structureCell(), squares.structure(), squares.hidden());
          if (squares.fog() != null) maps.fog(map, squares.fogCell(), squares.fog());
          maps.bumpVersion(map);
          scenes.bumpActiveLightVersion(campaign);
          return CampaignCommands.Change.unchanged(clock, Map.of("mapId", map));
        });
  }

  @Transactional(readOnly = true)
  public List<Grid> list(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return maps.list(campaign);
  }

  @Transactional(readOnly = true)
  public View view(UUID campaign, UUID actor, UUID id) {
    campaigns.requireDm(campaign, actor);
    var grid = require(campaign, id);
    return new View(grid, maps.markings(id));
  }

  Grid require(UUID campaign, UUID id) {
    return maps.ready(campaign, id)
        .orElseThrow(() -> new CampaignException(CampaignException.Code.NOT_FOUND));
  }

  private static void check(Grid grid, String field, List<Cell> cells) {
    if (cells.stream().anyMatch(cell -> !grid.contains(cell))) throw invalid(field, "OUT_OF_RANGE");
  }

  private static CampaignException invalid(String field, String code) {
    return new CampaignException(new CampaignException.FieldError(field, code));
  }
}
