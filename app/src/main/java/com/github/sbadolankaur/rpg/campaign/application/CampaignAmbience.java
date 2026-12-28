package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class CampaignAmbience {
  private final JdbcClient jdbc;
  private final Campaigns campaigns;
  private final EncounterNotifier notifier;

  CampaignAmbience(JdbcClient jdbc, Campaigns campaigns, EncounterNotifier notifier) {
    this.jdbc = jdbc;
    this.campaigns = campaigns;
    this.notifier = notifier;
  }

  public State view(UUID campaign, UUID dm) {
    campaigns.requireDm(campaign, dm);
    return state(campaign);
  }

  public List<Music> music(UUID campaign, UUID dm) {
    campaigns.requireDm(campaign, dm);
    return jdbc.sql(
            """
        SELECT id, name FROM campaign_sound WHERE campaign_id = ? AND kind = 'music'
        ORDER BY name, id
        """)
        .param(campaign)
        .query((rs, index) -> new Music(rs.getObject("id", UUID.class), rs.getString("name")))
        .list();
  }

  public void sceneChoice(UUID campaign, UUID scene, String raw) {
    var selected = parse(campaign, raw, "soundId");
    jdbc.sql("UPDATE scene SET sound_id = ?, sound_silent = ? WHERE campaign_id = ? AND id = ?")
        .params(selected.track(), selected.silence(), campaign, scene)
        .update();
  }

  public void encounterChoice(UUID campaign, UUID encounter, String start, String end) {
    var first = parse(campaign, start, "soundId");
    var last = "scene".equals(end) ? Choice.KEEP : parse(campaign, end, "endSoundId");
    jdbc.sql(
            """
        UPDATE encounter SET sound_id = ?, sound_silent = ?,
            end_sound_id = ?, end_sound_silent = ?, resume_scene_sound = ?
        WHERE campaign_id = ? AND id = ?
        """)
        .params(
            first.track(),
            first.silence(),
            last.track(),
            last.silence(),
            "scene".equals(end),
            campaign,
            encounter)
        .update();
  }

  public boolean sceneActivated(UUID campaign, UUID scene) {
    var choice =
        jdbc.sql("SELECT sound_id, sound_silent FROM scene WHERE campaign_id = ? AND id = ?")
            .params(campaign, scene)
            .query(this::choice)
            .single();
    return select(campaign, choice);
  }

  public boolean encounterStarted(UUID campaign, UUID encounter) {
    jdbc.sql(
            """
        UPDATE encounter SET previous_sound_id = (
            SELECT sound_id FROM campaign_ambience WHERE campaign_id = ?)
        WHERE campaign_id = ? AND id = ?
        """)
        .params(campaign, campaign, encounter)
        .update();
    var first =
        jdbc.sql(
                """
        SELECT sound_id, sound_silent FROM encounter WHERE campaign_id = ? AND id = ?
        """)
            .params(campaign, encounter)
            .query(this::choice)
            .single();
    return select(campaign, first);
  }

  public boolean encounterEnded(UUID campaign, UUID encounter) {
    var end =
        jdbc.sql(
                """
        SELECT end_sound_id, end_sound_silent, resume_scene_sound, previous_sound_id
        FROM encounter WHERE campaign_id = ? AND id = ?
        """)
            .params(campaign, encounter)
            .query(
                (rs, index) ->
                    new End(
                        new Choice(
                            rs.getObject("end_sound_id", UUID.class),
                            rs.getBoolean("end_sound_silent")),
                        rs.getBoolean("resume_scene_sound"),
                        rs.getObject("previous_sound_id", UUID.class)))
            .single();
    if (!end.resume()) return select(campaign, end.choice());
    var active =
        jdbc.sql("SELECT sound_id, sound_silent FROM scene WHERE campaign_id = ? AND active")
            .param(campaign)
            .query(this::choice)
            .optional()
            .orElse(Choice.KEEP);
    return select(campaign, active.equals(Choice.KEEP) ? new Choice(end.previous(), true) : active);
  }

  public void remove(UUID campaign, UUID track) {
    if (track.equals(state(campaign).soundId())) select(campaign, new Choice(null, true));
  }

  private State state(UUID campaign) {
    return jdbc.sql(
            """
        SELECT a.sound_id, a.revision, s.name
        FROM campaign_ambience a LEFT JOIN campaign_sound s
           ON s.campaign_id = a.campaign_id AND s.id = a.sound_id
        WHERE a.campaign_id = ?
        """)
        .param(campaign)
        .query(
            (rs, index) ->
                new State(
                    rs.getObject("sound_id", UUID.class),
                    rs.getString("name"),
                    rs.getLong("revision")))
        .optional()
        .orElse(new State(null, null, 0));
  }

  private boolean select(UUID campaign, Choice choice) {
    if (choice.equals(Choice.KEEP)) return false;
    int changed =
        jdbc.sql(
                """
        INSERT INTO campaign_ambience (campaign_id, sound_id, revision) VALUES (:campaign, :sound, 1)
        ON CONFLICT (campaign_id) DO UPDATE SET
            sound_id = EXCLUDED.sound_id, revision = campaign_ambience.revision + 1
        WHERE campaign_ambience.sound_id IS DISTINCT FROM EXCLUDED.sound_id
        """)
            .param("campaign", campaign)
            .param("sound", choice.track(), Types.OTHER)
            .update();
    if (changed != 0) notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, "DM", null);
    return true;
  }

  private Choice parse(UUID campaign, String raw, String field) {
    if (raw == null || raw.isBlank()) return Choice.KEEP;
    if ("none".equals(raw)) return new Choice(null, true);
    UUID id;
    try {
      id = UUID.fromString(raw);
    } catch (IllegalArgumentException invalid) {
      throw new CampaignException(new FieldError(field, "INCORRECT"));
    }
    if (!jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM campaign_sound WHERE campaign_id = ? AND id = ? AND kind = 'music')
        """)
        .params(campaign, id)
        .query(Boolean.class)
        .single()) throw new CampaignException(new FieldError(field, "INCORRECT"));
    return new Choice(id, false);
  }

  private Choice choice(ResultSet row, int index) throws SQLException {
    return new Choice(row.getObject("sound_id", UUID.class), row.getBoolean("sound_silent"));
  }

  private record Choice(UUID track, boolean silence) {
    static final Choice KEEP = new Choice(null, false);
  }

  private record End(Choice choice, boolean resume, UUID previous) {}

  public record State(UUID soundId, String name, long revision) {}

  public record Music(UUID id, String name) {}
}
