package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AfflictionStore {
  private final JdbcClient jdbc;

  public AfflictionStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public Map<UUID, Affliction> forCombatant(UUID combatant) {
    return load("a.combatant_id = ?", combatant);
  }

  public Map<UUID, Affliction> forCharacter(UUID campaign, UUID character) {
    return load(
        """
        EXISTS (SELECT 1 FROM combatant c JOIN encounter e ON c.encounter_id = e.id
            WHERE c.id = a.combatant_id AND e.campaign_id = ? AND c.character_id = ?)
        """,
        campaign,
        character);
  }

  private Map<UUID, Affliction> load(String scope, UUID... ids) {
    return jdbc
        .sql(
            """
        SELECT a.id, a.kind, a.state, a.ends_at_clock, a.ended_at_clock, a.end_reason
        FROM affliction a WHERE
        """
                + scope
                + " ORDER BY a.id")
        .params(java.util.Arrays.asList(ids))
        .query(
            (row, index) ->
                new Affliction(
                    row.getObject(1, UUID.class), Affliction.Kind.valueOf(row.getString(2)),
                    Affliction.State.valueOf(row.getString(3)), row.getObject(4, Long.class),
                    row.getObject(5, Long.class), row.getString(6)))
        .list()
        .stream()
        .collect(Collectors.toUnmodifiableMap(Affliction::id, instance -> instance));
  }

  public List<CureChoice> activeCures(UUID encounter) {
    return jdbc.sql(
            """
        SELECT a.id, c.id, a.kind, a.definition_key
        FROM affliction a JOIN combatant c ON a.combatant_id = c.id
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
    update(affliction, "a.combatant_id = ?", List.of(combatant));
  }

  public void updateForCharacter(UUID campaign, UUID character, Affliction affliction) {
    update(
        affliction,
        """
        EXISTS (SELECT 1 FROM combatant c JOIN encounter e ON c.encounter_id = e.id
            WHERE c.id = a.combatant_id AND e.campaign_id = ? AND c.character_id = ?)
        """,
        List.of(campaign, character));
  }

  private void update(Affliction affliction, String scope, List<UUID> ids) {
    var arguments = new java.util.ArrayList<Object>(6);
    arguments.add(affliction.state().name());
    arguments.add(affliction.endedAt());
    arguments.add(affliction.endReason());
    arguments.add(affliction.id());
    arguments.addAll(ids);
    int changed =
        jdbc.sql(
                """
        UPDATE affliction a SET state = ?, ended_at_clock = ?, end_reason = ?
        WHERE a.id = ? AND
        """
                    + scope)
            .params(arguments)
            .update();
    if (changed != 1)
      throw new IllegalStateException("Affliction changed while the encounter was locked");
  }
}
