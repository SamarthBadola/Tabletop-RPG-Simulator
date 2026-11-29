package com.github.sbadolankaur.rpg.encounter.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.encounter.persistence.MapStore.Stored;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/** The map of an encounter and the squares of its combatants survive a save and a reload. */
@Testcontainers
class MapStoreIT {
  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(DockerImageName.parse("postgres:16.16"));

  @Test
  void aMapAndItsPositionsRoundTripAndAReplacementForgetsThePositions() {
    Flyway.configure()
        .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
        .load()
        .migrate();
    try (var dataSource =
        new SingleConnectionDataSource(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(), true)) {
      var jdbc = JdbcClient.create(dataSource);
      // Temporary copies without foreign keys shadow the real tables on this one connection, so
      // a map and a position need no campaign, encounter or combatant rows around them.
      jdbc.sql("CREATE TEMP TABLE combatant (LIKE public.combatant INCLUDING ALL)").update();
      jdbc.sql("CREATE TEMP TABLE encounter_map (LIKE public.encounter_map INCLUDING ALL)")
          .update();
      jdbc.sql(
              "CREATE TEMP TABLE combatant_position (LIKE public.combatant_position INCLUDING ALL)")
          .update();
      var store = new MapStore(jdbc);

      UUID encounter = UUID.randomUUID();
      UUID other = UUID.randomUUID();
      UUID troll = UUID.randomUUID();
      UUID goblin = UUID.randomUUID();
      UUID stranger = UUID.randomUUID();
      combatant(jdbc, troll, encounter, 1);
      combatant(jdbc, goblin, encounter, 2);
      combatant(jdbc, stranger, other, 1);

      assertThat(store.exists(encounter)).isFalse();
      assertThat(store.find(encounter)).isEmpty();

      store.save(encounter, new Stored(3, 2, List.of("111", "101")));
      assertThat(store.exists(encounter)).isTrue();
      assertThat(store.find(encounter).orElseThrow())
          .isEqualTo(new Stored(3, 2, List.of("111", "101")));

      store.place(goblin, new Cell(2, 0));
      store.place(troll, new Cell(0, 1));
      store.place(troll, new Cell(1, 0));
      store.place(stranger, new Cell(0, 0));
      assertThat(store.positions(encounter))
          .containsExactly(
              java.util.Map.entry(troll, new Cell(1, 0)),
              java.util.Map.entry(goblin, new Cell(2, 0)));

      store.save(encounter, new Stored(2, 1, List.of("11")));
      assertThat(store.find(encounter).orElseThrow()).isEqualTo(new Stored(2, 1, List.of("11")));
      assertThat(store.positions(encounter)).isEmpty();
      assertThat(store.positions(other)).containsOnlyKeys(stranger);
    }
  }

  private static void combatant(JdbcClient jdbc, UUID id, UUID encounter, int ordinal) {
    jdbc.sql(
            """
        INSERT INTO combatant (id, encounter_id, monster_key, ordinal, tactics, npc_vitals)
        VALUES (?, ?, 'srd-5.1:troll', ?, '{}'::jsonb, '{}'::jsonb)
        """)
        .params(id, encounter, ordinal)
        .update();
  }
}
