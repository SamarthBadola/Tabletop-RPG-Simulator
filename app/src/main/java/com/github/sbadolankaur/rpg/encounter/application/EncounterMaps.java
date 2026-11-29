package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.persistence.MapStore;
import com.github.sbadolankaur.rpg.encounter.persistence.MapStore.Stored;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.InvalidRequestException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The map of an encounter and where its creatures stand. An encounter with a map is a mapped
 * encounter: movement then goes through the map and manual moves are refused (E-158).
 */
@Service
public class EncounterMaps {
  private final EncounterCommands commands;
  private final MapStore maps;

  EncounterMaps(EncounterCommands commands, MapStore maps) {
    this.commands = commands;
    this.maps = maps;
  }

  /** The rows of digits of a map: 0 is blocked, 1 to 9 is the cost multiplier of the square. */
  public record Terrain(List<String> rows) {
    public Terrain {
      if (rows == null || rows.isEmpty()) throw EncounterCommands.invalid();
      rows = List.copyOf(rows);
    }
  }

  /** A combatant and the top-left square of its footprint. */
  public record Spot(UUID combatantId, int x, int y) {
    public Spot {
      if (combatantId == null) throw EncounterCommands.invalid();
    }
  }

  /** Gives a setup encounter a map. An earlier map and every position are forgotten. */
  public Reply assign(UUID campaign, UUID id, UUID actor, Envelope envelope, Terrain form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "assign-map",
        form,
        false,
        context -> {
          if (context.table.phase() != Phase.SETUP)
            throw new CampaignException(Code.ENCOUNTER_STARTED);
          var terrain = terrain(form.rows());
          maps.save(id, new Stored(terrain.width(), terrain.height(), form.rows()));
          context.dm("MapAssigned", Map.of("width", terrain.width(), "height", terrain.height()));
        });
  }

  /** Puts a combatant on a square of the map. */
  public Reply place(UUID campaign, UUID id, UUID actor, Envelope envelope, Spot form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "place-combatant",
        form,
        false,
        context -> {
          if (context.table.phase() == Phase.FINISHED) throw EncounterCommands.invalid();
          var stored = maps.find(id).orElseThrow(EncounterCommands::invalid);
          var terrain = terrain(stored.rows());
          context.creature(form.combatantId());
          if (!terrain.inside(form.x(), form.y()) || terrain.blocked(form.x(), form.y()))
            throw EncounterCommands.invalid();
          maps.place(form.combatantId(), new Cell(form.x(), form.y()));
          context.dm(
              "CombatantPlaced",
              Map.of("combatantId", form.combatantId(), "x", form.x(), "y", form.y()));
        });
  }

  private static GridMap terrain(List<String> rows) {
    try {
      return GridMap.of(rows.getFirst().length(), rows.size(), rows, List.of());
    } catch (InvalidRequestException bad) {
      throw EncounterCommands.invalid();
    }
  }
}
