package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AfflictionStore {
  private static final String FOR_COMBATANT =
      """
      (a.combatant_id = ? OR a.character_id = (SELECT character_id FROM combatant WHERE id = ?))
      """;
  private static final String FOR_CHARACTER =
      """
      (a.character_id IN (SELECT id FROM player_character WHERE campaign_id = ? AND id = ?)
        OR EXISTS (SELECT 1 FROM combatant c JOIN encounter e ON c.encounter_id = e.id
            WHERE c.id = a.combatant_id AND e.campaign_id = ? AND c.character_id = ?))
      """;
  private static final String COLUMNS =
      """
      a.id, a.kind, a.state, a.ends_at_clock, a.ended_at_clock, a.end_reason,
      COALESCE(a.character_id, a.combatant_id) AS creature_id, a.definition_key, a.started_at_clock,
      a.progress, a.caused_by, a.condition_roll::integer AS condition_roll, a.chosen_condition,
      a.dm_toggle_on, a.dm_note, a.activation_at_clock, a.activation_applied,
      a.current_dc::integer AS current_dc, a.suppressed_until_clock, a.next_repeat_at_clock
      """;
  private final JdbcClient jdbc;

  public AfflictionStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public Map<UUID, Affliction> forCombatant(UUID combatant) {
    return load(FOR_COMBATANT, combatant, combatant);
  }

  public Map<UUID, Affliction> forCharacter(UUID campaign, UUID character) {
    return load(FOR_CHARACTER, campaign, character, campaign, character);
  }

  private Map<UUID, Affliction> load(String scope, UUID... ids) {
    return jdbc
        .sql("SELECT " + COLUMNS + " FROM affliction a WHERE " + scope + " ORDER BY a.id")
        .params(java.util.Arrays.asList(ids))
        .query(AfflictionStore::row)
        .list()
        .stream()
        .collect(Collectors.toUnmodifiableMap(Affliction::id, instance -> instance));
  }

  private static Affliction row(ResultSet row, int index) throws SQLException {
    return new Affliction(
        row.getObject("id", UUID.class),
        Affliction.Kind.valueOf(row.getString("kind")),
        Affliction.State.valueOf(row.getString("state")),
        row.getObject("ends_at_clock", Long.class),
        row.getObject("ended_at_clock", Long.class),
        row.getString("end_reason"),
        row.getObject("creature_id", UUID.class),
        null,
        row.getString("definition_key"),
        row.getLong("started_at_clock"),
        row.getInt("progress"),
        row.getObject("caused_by", UUID.class),
        new Affliction.Details(
            row.getObject("condition_roll", Integer.class),
            row.getString("chosen_condition"),
            row.getBoolean("dm_toggle_on"),
            row.getString("dm_note")),
        new Affliction.Timing(
            row.getObject("activation_at_clock", Long.class),
            row.getBoolean("activation_applied"),
            row.getObject("current_dc", Integer.class),
            row.getObject("suppressed_until_clock", Long.class),
            row.getObject("next_repeat_at_clock", Long.class)));
  }

  public void insert(UUID combatant, UUID character, String source, Affliction affliction) {
    jdbc.sql(
            """
        INSERT INTO affliction (id, combatant_id, character_id, kind, state, definition_key, source,
            started_at_clock, ends_at_clock, progress, caused_by,
            condition_roll, chosen_condition, dm_toggle_on, dm_note,
            activation_at_clock, activation_applied, current_dc, suppressed_until_clock, next_repeat_at_clock)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """)
        .params(
            affliction.id(),
            character == null ? combatant : null,
            character,
            affliction.kind().name(),
            affliction.state().name(),
            affliction.definitionKey(),
            source,
            affliction.startedAt(),
            affliction.endsAt(),
            affliction.progress(),
            affliction.causedBy(),
            affliction.details().conditionRoll(),
            affliction.details().chosenCondition(),
            affliction.details().toggleOn(),
            affliction.details().note(),
            affliction.timing().activationAt(),
            affliction.timing().applied(),
            affliction.timing().currentDc(),
            affliction.timing().suppressedUntil(),
            affliction.timing().nextRepeatAt())
        .update();
  }

  public record Active(UUID target, Affliction affliction) {}

  public List<Active> inEncounter(UUID encounter, Long expiringBy) {
    return jdbc.sql(
            "SELECT c.id AS target_id, "
                + COLUMNS
                + """
        FROM affliction a JOIN combatant c ON (a.combatant_id = c.id OR a.character_id = c.character_id)
        WHERE c.encounter_id = ? AND a.state <> 'ENDED' AND (?::bigint IS NULL OR a.ends_at_clock <= ?)
        ORDER BY a.ends_at_clock NULLS LAST, a.id
        """)
        .params(encounter, expiringBy, expiringBy)
        .query((r, i) -> new Active(r.getObject("target_id", UUID.class), row(r, i)))
        .list();
  }

  public record Activation(UUID target, UUID encounter, Affliction instance) {}

  public List<Activation> activatingInCampaign(UUID campaign, long end) {
    return jdbc.sql(
            "SELECT COALESCE(pc.id, c.id) AS target_id, "
                + "CASE WHEN pc.id IS NULL THEN e.id END AS encounter_id, "
                + COLUMNS
                + """
        FROM affliction a
        LEFT JOIN combatant c ON c.id = a.combatant_id
        LEFT JOIN encounter e ON e.id = c.encounter_id
        LEFT JOIN player_character pc ON pc.id = COALESCE(a.character_id, c.character_id)
        WHERE COALESCE(pc.campaign_id, e.campaign_id) = ?
          AND ((a.state = 'ACTIVE' AND NOT a.activation_applied AND a.activation_at_clock <= ?)
            OR (a.state = 'SUPPRESSED' AND a.suppressed_until_clock <= ?)
            OR (a.state = 'ACTIVE' AND a.activation_applied AND a.next_repeat_at_clock <= ?))
        ORDER BY CASE WHEN a.state = 'SUPPRESSED' THEN a.suppressed_until_clock
                      WHEN a.activation_applied THEN a.next_repeat_at_clock
                      ELSE a.activation_at_clock END, a.id
        """)
        .params(campaign, end, end, end)
        .query(
            (r, i) ->
                new Activation(
                    r.getObject("target_id", UUID.class),
                    r.getObject("encounter_id", UUID.class),
                    row(r, i)))
        .list();
  }

  public record Expiration(UUID target, boolean character, Affliction before) {
    public Affliction ended() {
      return before.ended(before.endsAt(), Affliction.EXPIRED);
    }

    public com.github.sbadolankaur.rpg.engine.rest.RestResolver.Event event() {
      return new com.github.sbadolankaur.rpg.engine.rest.RestResolver.Event(
          "AfflictionEnded",
          before.endsAt(),
          target,
          Map.of("afflictionId", before.id(), "reason", Affliction.EXPIRED));
    }
  }

  public List<Expiration> expiringInCampaign(UUID campaign, long end) {
    return jdbc.sql(
            "SELECT COALESCE(pc.id, c.id) AS target_id, pc.id IS NOT NULL AS character, "
                + COLUMNS
                + """
        FROM affliction a
        LEFT JOIN combatant c ON c.id = a.combatant_id
        LEFT JOIN encounter e ON e.id = c.encounter_id
        LEFT JOIN player_character pc ON pc.id = COALESCE(a.character_id, c.character_id)
        WHERE COALESCE(pc.campaign_id, e.campaign_id) = ?
          AND a.state <> 'ENDED' AND a.ends_at_clock <= ?
        ORDER BY a.ends_at_clock, a.id
        """)
        .params(campaign, end)
        .query(
            (r, i) ->
                new Expiration(
                    r.getObject("target_id", UUID.class), r.getBoolean("character"), row(r, i)))
        .list();
  }

  public List<CureChoice> activeCures(UUID encounter) {
    return jdbc.sql(
            """
        SELECT a.id, c.id, a.kind, a.definition_key
        FROM affliction a JOIN combatant c ON (a.combatant_id = c.id OR a.character_id = c.character_id)
        JOIN encounter e ON c.encounter_id = e.id
        JOIN game_clock g ON e.campaign_id = g.campaign_id
        WHERE e.id = ? AND a.state = 'ACTIVE' AND a.kind IN ('DISEASE', 'POISON')
          AND (a.ends_at_clock IS NULL OR a.ends_at_clock > g.game_seconds)
        ORDER BY a.definition_key, a.id
        """)
        .param(encounter)
        .query(
            (row, index) ->
                new CureChoice(
                    row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                    Affliction.Kind.valueOf(row.getString(3)), row.getString(4)))
        .list();
  }

  public record CureChoice(UUID id, UUID target, Affliction.Kind kind, String definitionKey) {}

  public void update(UUID combatant, Affliction affliction) {
    update(affliction, FOR_COMBATANT, List.of(combatant, combatant));
  }

  public void updateForCharacter(UUID campaign, UUID character, Affliction affliction) {
    update(affliction, FOR_CHARACTER, List.of(campaign, character, campaign, character));
  }

  private void update(Affliction affliction, String scope, List<UUID> ids) {
    var arguments = new java.util.ArrayList<Object>(6);
    arguments.add(affliction.state().name());
    arguments.add(affliction.endedAt());
    arguments.add(affliction.endReason());
    arguments.add(affliction.progress());
    arguments.add(affliction.details().toggleOn());
    arguments.add(affliction.endsAt());
    arguments.add(affliction.timing().applied());
    arguments.add(affliction.timing().currentDc());
    arguments.add(affliction.timing().suppressedUntil());
    arguments.add(affliction.timing().nextRepeatAt());
    arguments.add(affliction.id());
    arguments.addAll(ids);
    int changed =
        jdbc.sql(
                """
        UPDATE affliction a SET state = ?, ended_at_clock = ?, end_reason = ?, progress = ?, dm_toggle_on = ?,
            ends_at_clock = ?, activation_applied = ?, current_dc = ?, suppressed_until_clock = ?, next_repeat_at_clock = ?
        WHERE a.id = ? AND
        """
                    + scope)
            .params(arguments)
            .update();
    if (changed != 1)
      throw new IllegalStateException("Affliction changed while the encounter was locked");
  }
}
