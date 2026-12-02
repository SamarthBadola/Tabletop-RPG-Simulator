package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.fall.Fall;
import com.github.sbadolankaur.rpg.engine.fall.FallState;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class FallStore {
  private final JdbcClient jdbc;

  FallStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record Event(Fall fall, Cell start, int enteredFeet, Long protectedUntil) {
    public Event withFall(Fall next) {
      return new Event(next, start, enteredFeet, protectedUntil);
    }

    public Event protectUntil(long time) {
      return new Event(fall, start, enteredFeet, time);
    }

    public boolean protectedAt(long time) {
      return protectedUntil != null && time < protectedUntil;
    }
  }

  public List<Event> active(UUID encounter) {
    return jdbc.sql(
            """
        SELECT id, combatant_id, cell_column, cell_row, entered_ft, distance_ft, remaining_ft,
            state, cause, override_dice, protected_until
        FROM fall_event
        WHERE encounter_id = ? AND state IN ('PENDING', 'DESCENDING')
        ORDER BY id
        """)
        .param(encounter)
        .query(
            (row, index) -> {
              int dice = row.getInt("override_dice");
              Integer overrideDice = row.wasNull() ? null : dice;
              return new Event(
                  new Fall(
                      row.getObject("id", UUID.class),
                      row.getObject("combatant_id", UUID.class),
                      row.getInt("distance_ft"),
                      row.getInt("remaining_ft"),
                      FallState.valueOf(row.getString("state")),
                      row.getString("cause"),
                      overrideDice),
                  new Cell(row.getInt("cell_column"), row.getInt("cell_row")),
                  row.getInt("entered_ft"),
                  row.getObject("protected_until", Long.class));
            })
        .list();
  }

  public void save(UUID encounter, Event event) {
    var fall = event.fall();
    jdbc.sql(
            """
        INSERT INTO fall_event (id, encounter_id, combatant_id, cell_column, cell_row, entered_ft,
            distance_ft, remaining_ft, state, cause, override_dice, protected_until)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (id) DO UPDATE
        SET remaining_ft = EXCLUDED.remaining_ft, state = EXCLUDED.state,
            protected_until = EXCLUDED.protected_until
        WHERE fall_event.encounter_id = EXCLUDED.encounter_id
            AND fall_event.state IN ('PENDING', 'DESCENDING')
        """)
        .params(
            fall.id(),
            encounter,
            fall.creature(),
            event.start().column(),
            event.start().row(),
            event.enteredFeet(),
            fall.distanceFeet(),
            fall.remainingFeet(),
            fall.state().name(),
            fall.cause(),
            fall.overrideDice(),
            event.protectedUntil())
        .update();
  }
}
