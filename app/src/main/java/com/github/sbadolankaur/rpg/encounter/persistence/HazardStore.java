package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.hazard.HazardInstance;
import com.github.sbadolankaur.rpg.engine.hazard.HazardState;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class HazardStore {
  private final JdbcClient jdbc;

  public HazardStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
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
        .query(
            (row, i) ->
                new HazardInstance(
                    row.getObject("id", UUID.class),
                    row.getString("definition_key"),
                    HazardState.valueOf(row.getString("state"))))
        .list();
  }

  public void insert(UUID scene, HazardInstance instance) {
    jdbc.sql(
            "INSERT INTO hazard_instance (id, scene_id, definition_key, state) VALUES (?, ?, ?, ?)")
        .params(instance.id(), scene, instance.definitionKey(), instance.state().name())
        .update();
  }
}
