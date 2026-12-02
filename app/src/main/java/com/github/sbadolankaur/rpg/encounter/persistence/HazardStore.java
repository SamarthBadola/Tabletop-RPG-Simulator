package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.hazard.HazardInstance;
import com.github.sbadolankaur.rpg.engine.hazard.HazardState;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class HazardStore {
  private static final TypeReference<List<Cell>> CELLS = new TypeReference<>() {};
  private final JdbcClient jdbc;
  private final JsonMapper json;

  public HazardStore(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  public record MapPlacement(
      UUID mapId, String mapName, List<Cell> triggerCells, List<Cell> areaCells) {
    public MapPlacement {
      triggerCells = List.copyOf(triggerCells);
      areaCells = List.copyOf(areaCells);
    }
  }

  public Map<UUID, MapPlacement> placementsForScene(UUID campaign, UUID scene) {
    var placements = new java.util.LinkedHashMap<UUID, MapPlacement>();
    jdbc.sql(
            """
        SELECT h.id, h.map_id, m.name, h.trigger_cells, h.area_cells
        FROM hazard_instance h
        JOIN scene s ON s.id = h.scene_id
        JOIN battle_map m ON m.id = h.map_id AND m.campaign_id = s.campaign_id
        WHERE s.campaign_id = ? AND s.id = ?
        ORDER BY h.id
        """)
        .params(campaign, scene)
        .query(
            (row, index) ->
                Map.entry(
                    row.getObject("id", UUID.class),
                    new MapPlacement(
                        row.getObject("map_id", UUID.class),
                        row.getString("name"),
                        json.readValue(row.getString("trigger_cells"), CELLS),
                        json.readValue(row.getString("area_cells"), CELLS))))
        .list()
        .forEach(entry -> placements.put(entry.getKey(), entry.getValue()));
    return Map.copyOf(placements);
  }

  public List<HazardInstance> forVisibleScene(UUID campaign, UUID scene) {
    return jdbc.sql(
            """
        SELECT h.id, h.definition_key, h.state
        FROM hazard_instance h JOIN scene s ON s.id = h.scene_id
        WHERE s.campaign_id = ? AND s.id = ? AND h.state <> 'HIDDEN'
        ORDER BY h.id
        """)
        .params(campaign, scene)
        .query(HazardStore::instance)
        .list();
  }

  public List<HazardInstance> forScene(UUID campaign, UUID scene) {
    return jdbc.sql(
            """
        SELECT h.id, h.definition_key, h.state
        FROM hazard_instance h JOIN scene s ON s.id = h.scene_id
        WHERE s.campaign_id = ? AND s.id = ?
        ORDER BY h.id
        """)
        .params(campaign, scene)
        .query(HazardStore::instance)
        .list();
  }

  public List<HazardInstance> forActiveScene(UUID campaign) {
    return jdbc.sql(
            """
        SELECT h.id, h.definition_key, h.state
        FROM hazard_instance h JOIN scene s ON s.id = h.scene_id
        WHERE s.campaign_id = ? AND s.active
        ORDER BY h.id
        """)
        .param(campaign)
        .query(HazardStore::instance)
        .list();
  }

  public Optional<HazardInstance> active(UUID campaign, UUID id) {
    return jdbc.sql(
            """
        SELECT h.id, h.definition_key, h.state
        FROM hazard_instance h JOIN scene s ON s.id = h.scene_id
        WHERE s.campaign_id = ? AND s.active AND h.id = ?
        """)
        .params(campaign, id)
        .query(HazardStore::instance)
        .optional();
  }

  public Optional<HazardInstance> find(UUID campaign, UUID scene, UUID id) {
    return jdbc.sql(
            """
        SELECT h.id, h.definition_key, h.state
        FROM hazard_instance h JOIN scene s ON s.id = h.scene_id
        WHERE s.campaign_id = ? AND s.id = ? AND h.id = ?
        """)
        .params(campaign, scene, id)
        .query(HazardStore::instance)
        .optional();
  }

  public boolean triggered(UUID id, UUID event) {
    return jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM hazard_trigger_log WHERE hazard_instance_id = ? AND trigger_event_id = ?)
        """)
        .params(id, event)
        .query(Boolean.class)
        .single();
  }

  public void fire(HazardInstance before, HazardInstance after, UUID event) {
    jdbc.sql("INSERT INTO hazard_trigger_log (hazard_instance_id, trigger_event_id) VALUES (?, ?)")
        .params(before.id(), event)
        .update();
    update(before, after);
  }

  public void update(HazardInstance before, HazardInstance after) {
    int updated =
        jdbc.sql("UPDATE hazard_instance SET state = ? WHERE id = ? AND state = ?")
            .params(after.state().name(), before.id(), before.state().name())
            .update();
    if (updated != 1)
      throw new IllegalStateException("Hazard changed while its campaign was locked");
  }

  private static HazardInstance instance(java.sql.ResultSet row, int i)
      throws java.sql.SQLException {
    return new HazardInstance(
        row.getObject("id", UUID.class),
        row.getString("definition_key"),
        HazardState.valueOf(row.getString("state")));
  }

  public void insert(UUID scene, HazardInstance instance, MapPlacement placement) {
    if (placement == null) {
      insert(scene, instance);
      return;
    }
    jdbc.sql(
            """
        INSERT INTO hazard_instance (id, scene_id, definition_key, state, map_id, trigger_cells, area_cells)
        VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb))
        """)
        .params(
            instance.id(),
            scene,
            instance.definitionKey(),
            instance.state().name(),
            placement.mapId(),
            json.writeValueAsString(placement.triggerCells()),
            json.writeValueAsString(placement.areaCells()))
        .update();
  }

  public void insert(UUID scene, HazardInstance instance) {
    jdbc.sql(
            "INSERT INTO hazard_instance (id, scene_id, definition_key, state) VALUES (?, ?, ?, ?)")
        .params(instance.id(), scene, instance.definitionKey(), instance.state().name())
        .update();
  }
}
