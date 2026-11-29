package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The map of an encounter and the squares its combatants stand on (Step 14). */
@Repository
public class MapStore {
  private final JdbcClient jdbc;

  MapStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The rows of digits of a map, one string per row, top row first. */
  public record Stored(int width, int height, List<String> rows) {
    public Stored {
      rows = List.copyOf(rows);
    }
  }

  public boolean exists(UUID encounter) {
    return jdbc.sql("SELECT count(*) FROM encounter_map WHERE encounter_id = ?")
            .param(encounter)
            .query(Long.class)
            .single()
        > 0;
  }

  public Optional<Stored> find(UUID encounter) {
    return jdbc.sql("SELECT width, height, cells FROM encounter_map WHERE encounter_id = ?")
        .param(encounter)
        .query(
            (rs, row) ->
                new Stored(
                    rs.getInt("width"),
                    rs.getInt("height"),
                    Arrays.asList(rs.getString("cells").split("\n", -1))))
        .optional();
  }

  /** Stores the map of an encounter, replacing an earlier one, and forgets every position. */
  public void save(UUID encounter, Stored map) {
    jdbc.sql(
            """
        INSERT INTO encounter_map (encounter_id, width, height, cells) VALUES (?,?,?,?)
        ON CONFLICT (encounter_id) DO UPDATE
        SET width = EXCLUDED.width, height = EXCLUDED.height, cells = EXCLUDED.cells
        """)
        .params(encounter, map.width(), map.height(), String.join("\n", map.rows()))
        .update();
    jdbc.sql(
            """
        DELETE FROM combatant_position
        WHERE combatant_id IN (SELECT id FROM combatant WHERE encounter_id = ?)
        """)
        .param(encounter)
        .update();
  }

  public void place(UUID combatant, Cell cell) {
    jdbc.sql(
            """
        INSERT INTO combatant_position (combatant_id, x, y) VALUES (?,?,?)
        ON CONFLICT (combatant_id) DO UPDATE SET x = EXCLUDED.x, y = EXCLUDED.y
        """)
        .params(combatant, cell.x(), cell.y())
        .update();
  }

  /** The anchor square of every placed combatant of the encounter. */
  public Map<UUID, Cell> positions(UUID encounter) {
    var placed = new LinkedHashMap<UUID, Cell>();
    jdbc.sql(
            """
        SELECT p.combatant_id, p.x, p.y FROM combatant_position p
        JOIN combatant c ON c.id = p.combatant_id
        WHERE c.encounter_id = ? ORDER BY c.ordinal
        """)
        .param(encounter)
        .query(
            (rs, row) -> {
              placed.put(
                  rs.getObject("combatant_id", UUID.class),
                  new Cell(rs.getInt("x"), rs.getInt("y")));
              return row;
            })
        .list();
    return placed;
  }
}
