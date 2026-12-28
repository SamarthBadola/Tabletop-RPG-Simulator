package com.github.sbadolankaur.rpg.campaign.persistence;

import com.github.sbadolankaur.rpg.campaign.application.CampaignView.SessionState;
import com.github.sbadolankaur.rpg.engine.light.LightLevel;
import com.github.sbadolankaur.rpg.engine.light.LightResult;
import com.github.sbadolankaur.rpg.engine.light.LightScene;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PlayStore {
  private final JdbcClient jdbc;

  public PlayStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<Session> latestSession(UUID campaign) {
    return jdbc.sql(
            """
        SELECT id, number, status, started_at FROM game_session
        WHERE campaign_id = ? ORDER BY number DESC LIMIT 1
        """)
        .param(campaign)
        .query(PlayStore::session)
        .optional();
  }

  public Optional<Session> session(UUID campaign, UUID id) {
    return jdbc.sql(
            """
        SELECT id, number, status, started_at FROM game_session WHERE campaign_id = ? AND id = ?
        """)
        .params(campaign, id)
        .query(PlayStore::session)
        .optional();
  }

  public void addSession(UUID campaign, UUID id, long number, OffsetDateTime time) {
    jdbc.sql(
            """
        INSERT INTO game_session (campaign_id, id, number, status, started_at) VALUES (?, ?, ?, 'ACTIVE', ?)
        """)
        .params(campaign, id, number, time)
        .update();
  }

  public void updateSession(UUID campaign, UUID id, SessionState state, OffsetDateTime ended) {
    jdbc.sql(
            """
        UPDATE game_session SET status = ?, ended_at = ? WHERE campaign_id = ? AND id = ?
        """)
        .params(state.name(), ended, campaign, id)
        .update();
  }

  public List<Scene> scenes(UUID campaign) {
    return jdbc.sql(
            """
        SELECT id, name, notes, ambient_light, active, sunlit, light_version FROM scene
        WHERE campaign_id = ? ORDER BY name, created_at, id
        """)
        .param(campaign)
        .query(PlayStore::scene)
        .list();
  }

  public Optional<Scene> currentScene(UUID campaign, boolean dm) {
    return currentScene(campaign, dm, false);
  }

  public Optional<Scene> currentScene(UUID campaign, boolean dm, boolean liveTable) {
    return jdbc.sql(
            """
        SELECT id, CASE WHEN ? THEN COALESCE(public_name, 'Current location') ELSE name END AS name,
          CASE WHEN ? THEN notes END AS notes, ambient_light, active, sunlit, light_version
        FROM scene WHERE campaign_id = ? AND active
        """)
        .params(liveTable && !dm, dm, campaign)
        .query(PlayStore::scene)
        .optional();
  }

  public Optional<Scene> scene(UUID campaign, UUID id) {
    return jdbc.sql(
            """
        SELECT id, name, notes, ambient_light, active, sunlit, light_version FROM scene
        WHERE campaign_id = ? AND id = ?
        """)
        .params(campaign, id)
        .query(PlayStore::scene)
        .optional();
  }

  public void addScene(
      UUID campaign,
      UUID id,
      String name,
      String notes,
      Light light,
      boolean sunlit,
      OffsetDateTime now) {
    jdbc.sql(
            """
        INSERT INTO scene (id, campaign_id, name, notes, ambient_light, sunlit, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)
        """)
        .params(id, campaign, name, notes, light.name(), sunlit, now)
        .update();
  }

  public boolean editScene(
      UUID campaign, UUID id, String name, String notes, Light light, boolean sunlit) {
    return jdbc.sql(
                """
        UPDATE scene
        SET name = ?, notes = ?,
            light_version = light_version + CASE WHEN ambient_light <> ? OR sunlit <> ? THEN 1 ELSE 0 END,
            ambient_light = ?, sunlit = ?
        WHERE campaign_id = ? AND id = ?
        """)
            .params(name, notes, light.name(), sunlit, light.name(), sunlit, campaign, id)
            .update()
        == 1;
  }

  public boolean hasRunningEncounter(UUID campaign) {
    return jdbc.sql(
            """
        SELECT EXISTS (
          SELECT 1 FROM encounter WHERE campaign_id = ? AND state IN ('INITIATIVE', 'ACTIVE')
        )
        """)
        .param(campaign)
        .query(Boolean.class)
        .single();
  }

  public Optional<SharedPlace> sharedPlace(UUID campaign) {
    return jdbc.sql(
            """
        SELECT COALESCE(public_name, 'Current location'), introduction, shared_image_id
        FROM scene WHERE campaign_id = ? AND active
        """)
        .param(campaign)
        .query(
            (row, index) -> new SharedPlace(row.getString(1), row.getString(2), row.getString(3)))
        .optional();
  }

  public boolean updatePresentation(UUID campaign, UUID scene, String name, String introduction) {
    return jdbc.sql(
            """
        UPDATE scene SET public_name = :name, introduction = :introduction
        WHERE campaign_id = :campaign AND id = :scene AND
          (public_name IS DISTINCT FROM :name OR introduction IS DISTINCT FROM :introduction)
        RETURNING active
        """)
        .param("name", name, java.sql.Types.VARCHAR)
        .param("introduction", introduction, java.sql.Types.VARCHAR)
        .param("campaign", campaign)
        .param("scene", scene)
        .query(Boolean.class)
        .optional()
        .orElse(false);
  }

  public Presentation presentation(UUID campaign, UUID scene) {
    return jdbc.sql(
            """
        SELECT public_name, introduction FROM scene WHERE campaign_id = ? AND id = ?
        """)
        .params(campaign, scene)
        .query((row, index) -> new Presentation(row.getString(1), row.getString(2)))
        .single();
  }

  public void rememberActivePlace(UUID campaign, UUID session) {
    jdbc.sql(
            """
        UPDATE game_session SET last_scene_id = (
          SELECT id FROM scene WHERE campaign_id = :campaign AND active
        ) WHERE campaign_id = :campaign AND id = :session
        """)
        .param("campaign", campaign)
        .param("session", session)
        .update();
  }

  public Optional<LastPlace> lastPlace(UUID campaign) {
    return jdbc.sql(
            """
        SELECT scene.id, scene.name
        FROM game_session AS session
        JOIN scene ON scene.id = session.last_scene_id AND scene.campaign_id = session.campaign_id
        WHERE session.campaign_id = ? AND session.status = 'ENDED'
        ORDER BY session.number DESC LIMIT 1
        """)
        .param(campaign)
        .query((row, index) -> new LastPlace(row.getObject(1, UUID.class), row.getString(2)))
        .optional();
  }

  public record Presentation(String publicName, String introduction) {}

  public record SharedPlace(String name, String introduction, String imageId) {}

  public record LastPlace(UUID id, String name) {}

  public Map<UUID, Light> lightOverrides(UUID scene) {
    return jdbc.sql(
            """
        SELECT character_id, light FROM scene_character_light_override WHERE scene_id = ?
        """)
        .param(scene)
        .query(
            rows -> {
              var values = new HashMap<UUID, Light>();
              while (rows.next()) {
                values.put(
                    rows.getObject("character_id", UUID.class),
                    Light.valueOf(rows.getString("light")));
              }
              return Map.copyOf(values);
            });
  }

  public boolean setLightOverride(UUID scene, UUID character, Light light) {
    int changed =
        light == null
            ? jdbc.sql(
                    "DELETE FROM scene_character_light_override WHERE scene_id = ? AND character_id = ?")
                .params(scene, character)
                .update()
            : jdbc.sql(
                    """
            INSERT INTO scene_character_light_override (scene_id, character_id, light) VALUES (?, ?, ?)
            ON CONFLICT (scene_id, character_id) DO UPDATE SET light = EXCLUDED.light
            WHERE scene_character_light_override.light <> EXCLUDED.light
            """)
                .params(scene, character, light.name())
                .update();
    if (changed == 0) return false;
    jdbc.sql("UPDATE scene SET light_version = light_version + 1 WHERE id = ?")
        .param(scene)
        .update();
    return true;
  }

  public void bumpActiveLightVersion(UUID campaign) {
    jdbc.sql("UPDATE scene SET light_version = light_version + 1 WHERE campaign_id = ? AND active")
        .param(campaign)
        .update();
  }

  public void clearScene(UUID campaign) {
    jdbc.sql("UPDATE scene SET active = FALSE WHERE campaign_id = ? AND active")
        .param(campaign)
        .update();
  }

  public String previewImage(UUID campaign, UUID scene) {
    return jdbc.sql("SELECT preview_image_id FROM scene WHERE campaign_id = ? AND id = ?")
        .params(campaign, scene)
        .query(String.class)
        .optional()
        .orElse(null);
  }

  public boolean activateScene(UUID campaign, UUID id, UUID session) {
    return jdbc.sql(
                """
        UPDATE scene SET active = TRUE, session_id = ?, shared_image_id = preview_image_id
        WHERE campaign_id = ? AND id = ?
        """)
            .params(session, campaign, id)
            .update()
        == 1;
  }

  private static Session session(ResultSet r, int i) throws SQLException {
    return new Session(
        r.getObject("id", UUID.class),
        r.getLong("number"),
        SessionState.valueOf(r.getString("status")),
        r.getObject("started_at", OffsetDateTime.class));
  }

  private static Scene scene(ResultSet r, int i) throws SQLException {
    return new Scene(
        r.getObject("id", UUID.class),
        r.getString("name"),
        r.getString("notes"),
        Light.valueOf(r.getString("ambient_light")),
        r.getBoolean("active"),
        r.getBoolean("sunlit"),
        r.getLong("light_version"));
  }

  public enum Light {
    BRIGHT(LightLevel.BRIGHT, "Bright light"),
    DIM(LightLevel.DIM, "Dim light"),
    DARK(LightLevel.DARKNESS, "Darkness");

    private final LightLevel level;
    private final String label;

    Light(LightLevel level, String label) {
      this.level = level;
      this.label = label;
    }

    public String label() {
      return label;
    }

    public LightResult override(boolean ambientSunlit) {
      return new LightResult(level, ambientSunlit && this != DARK);
    }
  }

  public record Session(UUID id, long number, SessionState state, OffsetDateTime startedAt) {}

  public record Scene(
      UUID id,
      String name,
      String notes,
      Light light,
      boolean active,
      boolean sunlit,
      long lightVersion) {
    public LightScene lighting() {
      return new LightScene(light.level, sunlit, lightVersion);
    }
  }
}
