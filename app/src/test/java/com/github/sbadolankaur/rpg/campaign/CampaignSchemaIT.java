package com.github.sbadolankaur.rpg.campaign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.DriverManager;
import java.sql.SQLException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
class CampaignSchemaIT {
  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(DockerImageName.parse("postgres:16.15"));

  @Test
  void upgradesAnInitializedInstallationWithoutReplacingItsAccounts() throws SQLException {
    var v1 = flyway("upgrade").target("1").load();
    v1.migrate();
    long originalFileNode = accountTableFileNode();
    try (var db = connect("upgrade");
        var sql = db.createStatement()) {
      sql.execute(
          """
          INSERT INTO app_user VALUES (
            '00000000-0000-0000-0000-000000000001', 'owner', 'existing-hash',
            'Owner', TRUE, CURRENT_TIMESTAMP
          )
          """);
      sql.execute("UPDATE instance_state SET initialized = TRUE");
    }

    flyway("upgrade").load().migrate();
    assertThat(accountTableFileNode()).isEqualTo(originalFileNode);

    try (var db = connect("upgrade");
        var sql = db.createStatement()) {
      try (var users =
          sql.executeQuery("SELECT username, instance_admin, password_hash FROM app_user")) {
        assertThat(users.next()).isTrue();
        assertThat(users.getString(1)).isEqualTo("owner");
        assertThat(users.getBoolean(2)).isTrue();
        assertThat("existing-hash".equals(users.getString(3))).isTrue();
      }
      try (var campaigns = sql.executeQuery("SELECT count(*) FROM campaign")) {
        assertThat(campaigns.next()).isTrue();
        assertThat(campaigns.getInt(1)).isZero();
      }
    }
  }

  @Test
  void equipmentMigrationsPreserveStepTenCoinsInventoryAndSpellbooks() throws SQLException {
    flyway("equipment_upgrade").target("21").load().migrate();
    try (var db = connect("equipment_upgrade");
        var sql = db.createStatement()) {
      sql.execute(
          """
          INSERT INTO app_user VALUES (
            '00000000-0000-0000-0000-000000000001', 'wizard', 'existing-hash',
            'Wizard', TRUE, CURRENT_TIMESTAMP);
          INSERT INTO campaign (id, name, created_at)
          VALUES ('00000000-0000-0000-0000-000000000002', 'Wizard table', CURRENT_TIMESTAMP);
          INSERT INTO campaign_member VALUES (
            '00000000-0000-0000-0000-000000000002',
            '00000000-0000-0000-0000-000000000001', 'DM', CURRENT_TIMESTAMP);
          INSERT INTO player_character (
            id, campaign_id, owner_id, name, species_key, fighting_style_key, hp_current, copper
          ) VALUES (
            '00000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000002',
            '00000000-0000-0000-0000-000000000001', 'Wizard', 'srd-5.1:human', 'none', 6, 157
          );
          INSERT INTO pc_class (player_character_id, class_key, level)
          VALUES ('00000000-0000-0000-0000-000000000003', 'srd-5.1:wizard', 1);
          INSERT INTO pc_spell (player_character_id, class_key, spell_key, sources, prepared)
          VALUES ('00000000-0000-0000-0000-000000000003', 'srd-5.1:wizard',
                  'srd-5.1:shield', ARRAY['SPELLBOOK','PREPARED'], TRUE);
          INSERT INTO inventory_item VALUES (
            '00000000-0000-0000-0000-000000000004', '00000000-0000-0000-0000-000000000003',
            'srd-5.1:dagger', 1, 'MAIN_HAND'
          )
          """);
    }

    flyway("equipment_upgrade").load().migrate();
    try (var db = connect("equipment_upgrade");
        var sql = db.createStatement();
        var row =
            sql.executeQuery(
                """
            SELECT c.copper, c.silver, c.electrum, c.gold, c.platinum, i.identified,
                   i.equipment_slot, s.spell_key, s.prepared, s.sources @> ARRAY['SPELLBOOK']
            FROM player_character c
            JOIN inventory_item i ON i.player_character_id = c.id
            JOIN pc_spell s ON s.player_character_id = c.id
            """)) {
      assertThat(row.next()).isTrue();
      assertThat(row.getLong(1)).isEqualTo(157);
      for (int i = 2; i <= 5; i++) assertThat(row.getLong(i)).isZero();
      assertThat(row.getBoolean(6)).isTrue();
      assertThat(row.getString(7)).isEqualTo("MAIN_HAND");
      assertThat(row.getString(8)).isEqualTo("srd-5.1:shield");
      assertThat(row.getBoolean(9)).isTrue();
      assertThat(row.getBoolean(10)).isTrue();
      assertThat(row.next()).isFalse();
    }
  }

  private static long accountTableFileNode() throws SQLException {
    try (var db = connect("upgrade");
        var sql = db.createStatement();
        var row = sql.executeQuery("SELECT pg_relation_filenode('app_user'::regclass)")) {
      row.next();
      return row.getLong(1);
    }
  }

  @Test
  void freshSchemaRejectsASecondOpenSessionAndNegativeGameTime() throws SQLException {
    flyway("fresh").load().migrate();
    try (var db = connect("fresh");
        var sql = db.createStatement()) {
      sql.execute(
          """
          INSERT INTO campaign (id, name, created_at)
          VALUES ('00000000-0000-0000-0000-000000000001', 'Test campaign', CURRENT_TIMESTAMP)
          """);
      sql.execute(
          """
          INSERT INTO game_session (id, campaign_id, number, status, started_at)
          VALUES ('00000000-0000-0000-0000-000000000002',
                  '00000000-0000-0000-0000-000000000001', 1, 'PAUSED', CURRENT_TIMESTAMP)
          """);
      assertThatThrownBy(
              () ->
                  sql.execute(
                      """
          INSERT INTO game_session (id, campaign_id, number, status, started_at)
          VALUES ('00000000-0000-0000-0000-000000000003',
                  '00000000-0000-0000-0000-000000000001', 2, 'ACTIVE', CURRENT_TIMESTAMP)
          """))
          .isInstanceOf(SQLException.class)
          .hasMessageContaining("one_open_session");
      assertThatThrownBy(
              () ->
                  sql.execute(
                      """
          INSERT INTO game_clock (campaign_id, game_seconds)
          VALUES ('00000000-0000-0000-0000-000000000001', -1)
          """))
          .isInstanceOf(SQLException.class)
          .hasMessageContaining("clock_ok");
    }
  }

  @Test
  void pendingReactionHasExactlyOneOwnerAndValidDepthAndPoint() throws SQLException {
    flyway("reaction_window").load().migrate();
    try (var db = connect("reaction_window");
        var sql = db.createStatement()) {
      sql.execute(
          """
          INSERT INTO campaign (id, name, created_at)
          VALUES ('00000000-0000-0000-0000-000000000001', 'Reaction table', CURRENT_TIMESTAMP)
          """);
      sql.execute(
          """
          INSERT INTO encounter (id, campaign_id, name, state, round, budget, version)
          VALUES ('00000000-0000-0000-0000-000000000002',
                  '00000000-0000-0000-0000-000000000001', 'Reaction encounter',
                  'SETUP', 0, '{}', 0)
          """);
      String encounter = "'00000000-0000-0000-0000-000000000002'";
      String scene = "'00000000-0000-0000-0000-000000000003'";
      String insert =
          """
          INSERT INTO pending_reaction (id, campaign_id, encounter_id, scene_id,
                  opened_by_action_id, point, depth, offers, continuation, created_at)
          VALUES (gen_random_uuid(), '00000000-0000-0000-0000-000000000001',
                  %s, %s, gen_random_uuid(), '%s', %d, '[]', '{}', CURRENT_TIMESTAMP)
          """;
      for (String bad :
          java.util.List.of(
              insert.formatted("NULL", "NULL", "AFTER_HIT", 1),
              insert.formatted(encounter, scene, "AFTER_HIT", 1))) {
        assertThatThrownBy(() -> sql.execute(bad))
            .isInstanceOf(SQLException.class)
            .hasMessageContaining("pending_reaction_one_owner");
      }
      for (int depth : new int[] {0, 7}) {
        assertThatThrownBy(
                () -> sql.execute(insert.formatted(encounter, "NULL", "AFTER_HIT", depth)))
            .isInstanceOf(SQLException.class)
            .hasMessageContaining("pending_reaction_depth");
      }
      assertThatThrownBy(
              () -> sql.execute(insert.formatted(encounter, "NULL", "ON_DAMAGE_ROLL", 1)))
          .isInstanceOf(SQLException.class)
          .hasMessageContaining("pending_reaction_point");
      sql.execute(insert.formatted(encounter, "NULL", "AFTER_DAMAGE_ROLL", 6));
      assertThatThrownBy(() -> sql.execute(insert.formatted(encounter, "NULL", "AFTER_HIT", 1)))
          .isInstanceOf(SQLException.class)
          .hasMessageContaining("pending_reaction_encounter_id_key");
    }
  }

  private static org.flywaydb.core.api.configuration.FluentConfiguration flyway(String schema) {
    return Flyway.configure()
        .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
        .schemas(schema);
  }

  private static java.sql.Connection connect(String schema) throws SQLException {
    var connection =
        DriverManager.getConnection(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    connection.setSchema(schema);
    return connection;
  }
}
