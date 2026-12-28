package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.MapCueView;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class MapTriggers implements MapCueView {
  private static final String CUE_COLUMNS =
      "t.id, t.name, t.note, t.sound_id, t.linked_encounter_id";
  private final JdbcClient jdbc;
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final BattleMaps maps;

  MapTriggers(JdbcClient jdbc, Campaigns campaigns, CampaignCommands commands, BattleMaps maps) {
    this.jdbc = jdbc;
    this.campaigns = campaigns;
    this.commands = commands;
    this.maps = maps;
  }

  public CampaignCommands.Reply mark(
      UUID campaign, UUID dm, Envelope envelope, UUID map, Placement input) {
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.MAP_TRIGGER_ADD,
        new Marking(map, input),
        clock -> {
          var view = maps.view(campaign, dm, map);
          var grid = view.grid();
          var walls =
              view.markings().stream()
                  .filter(
                      mark ->
                          (mark.terrain() != null && "OBSTACLE".equals(mark.terrain().name()))
                              || (mark.structure() != null && mark.structure().blocksMovement()))
                  .map(mark -> mark.cell())
                  .collect(java.util.stream.Collectors.toSet());
          if (input.cells().stream()
              .anyMatch(
                  cell ->
                      cell.column() < 0
                          || cell.row() < 0
                          || cell.column() >= grid.columns()
                          || cell.row() >= grid.rows()
                          || walls.contains(cell))) throw invalid("cells", "INCORRECT");
          if (input.soundId() != null
              && !jdbc.sql(
                      """
          SELECT EXISTS (SELECT 1 FROM campaign_sound WHERE campaign_id = ? AND id = ? AND kind = 'music')
          """)
                  .params(campaign, input.soundId())
                  .query(Boolean.class)
                  .single()) throw invalid("soundId", "INCORRECT");
          if (input.encounterId() != null
              && !jdbc.sql(
                      """
          SELECT EXISTS (SELECT 1 FROM encounter WHERE campaign_id = ? AND id = ? AND state = 'SETUP')
          """)
                  .params(campaign, input.encounterId())
                  .query(Boolean.class)
                  .single()) throw invalid("encounterId", "INCORRECT");
          UUID id = commands.newActionId();
          jdbc.sql(
                  """
          INSERT INTO map_trigger (campaign_id, map_id, id, name, note, sound_id, linked_encounter_id)
          VALUES (?, ?, ?, ?, ?, ?, ?)
          """)
              .params(
                  campaign,
                  map,
                  id,
                  input.name(),
                  input.note(),
                  input.soundId(),
                  input.encounterId())
              .update();
          String cells =
              input.cells().stream()
                  .map(cell -> "[" + cell.column() + "," + cell.row() + "]")
                  .collect(java.util.stream.Collectors.joining(",", "[", "]"));
          jdbc.sql(
                  """
          INSERT INTO map_trigger_cell (map_id, column_number, row_number, trigger_id)
          SELECT :map, (cell->>0)::integer, (cell->>1)::integer, :id
          FROM jsonb_array_elements(CAST(:cells AS jsonb)) cell
          ON CONFLICT (map_id, column_number, row_number) DO UPDATE SET trigger_id = EXCLUDED.trigger_id
          """)
              .param("map", map)
              .param("id", id)
              .param("cells", cells)
              .update();
          jdbc.sql(
                  """
          DELETE FROM map_trigger t WHERE t.map_id = ? AND NOT EXISTS (
            SELECT 1 FROM map_trigger_cell c WHERE c.map_id = t.map_id AND c.trigger_id = t.id)
          """)
              .param(map)
              .update();
          var result = Map.of("triggerId", id, "mapId", map);
          return Change.at(clock, "MapTriggerAdded", Audience.DM, result, result);
        });
  }

  public CampaignCommands.Reply remove(
      UUID campaign, UUID dm, Envelope envelope, UUID map, UUID trigger) {
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.MAP_TRIGGER_REMOVE,
        Map.of("mapId", map, "triggerId", trigger),
        clock -> {
          if (jdbc.sql("DELETE FROM map_trigger WHERE campaign_id = ? AND map_id = ? AND id = ?")
                  .params(campaign, map, trigger)
                  .update()
              == 0) throw invalid("triggerId", "INCORRECT");
          var result = Map.of("mapId", map, "triggerId", trigger);
          return Change.at(clock, "MapTriggerRemoved", Audience.DM, result, result);
        });
  }

  public List<Cue> forMap(UUID campaign, UUID dm, UUID map) {
    campaigns.requireDm(campaign, dm);
    return jdbc.sql(
            "SELECT "
                + CUE_COLUMNS
                + " FROM map_trigger t WHERE t.campaign_id = ? AND t.map_id = ? ORDER BY t.name, t.id")
        .params(campaign, map)
        .query(this::cue)
        .list();
  }

  @Override
  public List<Cue> forScene(UUID campaign, UUID dm, UUID scene) {
    campaigns.requireDm(campaign, dm);
    return jdbc.sql(
            "SELECT "
                + CUE_COLUMNS
                + " "
                + """
        FROM map_trigger t WHERE t.campaign_id = ? AND EXISTS (
          SELECT 1 FROM encounter e WHERE e.campaign_id = t.campaign_id
            AND e.scene_id = ? AND e.map_id = t.map_id
        ) ORDER BY t.name, t.id
        """)
        .params(campaign, scene)
        .query(this::cue)
        .list();
  }

  List<Stepped> entered(UUID campaign, UUID map, UUID encounter, List<Step> steps) {
    var cues = new java.util.ArrayList<Stepped>();
    for (Step step : steps) {
      Cell before = step.before();
      Cell after = step.after();
      int edge = step.size() - 1;
      var seen =
          jdbc.sql(
                  """
          WITH entered AS (
            SELECT DISTINCT c.trigger_id FROM map_trigger_cell c JOIN map_trigger t
                ON t.map_id = c.map_id AND t.id = c.trigger_id
            WHERE t.campaign_id = :campaign AND c.map_id = :map
              AND c.column_number BETWEEN :x AND :right AND c.row_number BETWEEN :y AND :bottom
              AND NOT (c.column_number BETWEEN :bx AND :bright AND c.row_number BETWEEN :by AND :bbottom)
          ), used AS (
            INSERT INTO map_trigger_use (encounter_id, trigger_id)
            SELECT :encounter, trigger_id FROM entered
            ON CONFLICT DO NOTHING RETURNING trigger_id
          )
          SELECT %s FROM map_trigger t JOIN used ON t.id = used.trigger_id
          WHERE t.map_id = :map ORDER BY t.name, t.id
          """
                      .formatted(CUE_COLUMNS))
              .param("campaign", campaign)
              .param("map", map)
              .param("encounter", encounter)
              .param("x", after.column())
              .param("right", after.column() + edge)
              .param("y", after.row())
              .param("bottom", after.row() + edge)
              .param("bx", before.column())
              .param("bright", before.column() + edge)
              .param("by", before.row())
              .param("bbottom", before.row() + edge)
              .query(this::cue)
              .list();
      for (var cue : seen) cues.add(new Stepped(step.token(), cue));
    }
    return List.copyOf(cues);
  }

  private Cue cue(ResultSet row, int index) throws SQLException {
    return new Cue(
        row.getObject("id", UUID.class),
        row.getString("name"),
        row.getString("note"),
        row.getObject("sound_id", UUID.class),
        row.getObject("linked_encounter_id", UUID.class));
  }

  private static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  public record Placement(
      List<Cell> cells, String name, UUID soundId, UUID encounterId, String note) {
    public Placement {
      if (cells == null || cells.isEmpty()) throw invalid("cells", "REQUIRED");
      if (cells.size() > 40000 || new HashSet<>(cells).size() != cells.size())
        throw invalid("cells", "INCORRECT");
      cells =
          cells.stream()
              .sorted(Comparator.comparingInt(Cell::row).thenComparingInt(Cell::column))
              .toList();
      if (name == null || name.isBlank()) throw invalid("name", "REQUIRED");
      name = name.strip();
      if (name.codePointCount(0, name.length()) > 40) throw invalid("name", "OUT_OF_RANGE");
      if (note != null && note.codePointCount(0, note.length()) > 300)
        throw invalid("note", "OUT_OF_RANGE");
    }
  }

  record Step(String token, Cell before, Cell after, int size) {}

  public record Stepped(String token, Cue cue) {}

  private record Marking(UUID map, Placement placement) {}
}
