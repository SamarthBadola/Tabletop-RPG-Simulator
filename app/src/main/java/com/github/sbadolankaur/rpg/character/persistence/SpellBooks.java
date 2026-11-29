package com.github.sbadolankaur.rpg.character.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SpellBooks {
  private final JdbcClient jdbc;

  SpellBooks(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<Selection> selections(UUID character) {
    return jdbc.sql(
            """
        SELECT class_key, spell_key, source
        FROM pc_spell, LATERAL unnest(CASE WHEN cardinality(sources) > 0 THEN sources
            WHEN prepared THEN ARRAY['PREPARED'] ELSE ARRAY['KNOWN'] END) AS spell_source(source)
        WHERE player_character_id = ?
        ORDER BY class_key, spell_key, source
        """)
        .param(character)
        .query(
            (row, index) ->
                new Selection(row.getString(1), row.getString(2), Source.valueOf(row.getString(3))))
        .list();
  }

  public void add(UUID character, Selection selection) {
    jdbc.sql(
            """
        INSERT INTO pc_spell (player_character_id, class_key, spell_key, sources, prepared)
        VALUES (?, ?, ?, ARRAY[?]::text[], ?)
        ON CONFLICT (player_character_id, class_key, spell_key) DO UPDATE
        SET sources = (SELECT ARRAY(
            SELECT DISTINCT unnest(
              CASE WHEN cardinality(pc_spell.sources) > 0 THEN pc_spell.sources
                   WHEN pc_spell.prepared THEN ARRAY['PREPARED'] ELSE ARRAY['KNOWN'] END
              || EXCLUDED.sources))),
            prepared = pc_spell.prepared OR EXCLUDED.prepared
        """)
        .params(
            character,
            selection.classKey(),
            selection.spellKey(),
            selection.source().name(),
            selection.source() == Source.PREPARED || selection.source() == Source.ALWAYS_PREPARED)
        .update();
  }

  public Long preparedAfterRest(UUID character, String classKey) {
    return jdbc.sql(
            """
        SELECT last_spell_preparation_rest_seconds FROM pc_class
        WHERE player_character_id = ? AND class_key = ?
        """)
        .params(character, classKey)
        .query(Long.class)
        .optional()
        .orElse(null);
  }

  public void prepare(UUID character, String classKey, List<String> keys, long rest) {
    jdbc.sql(
            """
        DELETE FROM pc_spell
        WHERE player_character_id = ? AND class_key = ?
          AND (sources = ARRAY['PREPARED'] OR cardinality(sources) = 0 AND prepared)
        """)
        .params(character, classKey)
        .update();
    jdbc.sql(
            """
        UPDATE pc_spell SET sources = array_remove(sources, 'PREPARED'),
            prepared = 'ALWAYS_PREPARED' = ANY(sources)
        WHERE player_character_id = ? AND class_key = ? AND 'PREPARED' = ANY(sources)
        """)
        .params(character, classKey)
        .update();
    for (String key : keys) add(character, new Selection(classKey, key, Source.PREPARED));
    jdbc.sql(
            """
        UPDATE pc_class SET last_spell_preparation_rest_seconds = ?
        WHERE player_character_id = ? AND class_key = ?
        """)
        .params(rest, character, classKey)
        .update();
  }

  public enum Source {
    KNOWN,
    PREPARED,
    SPELLBOOK,
    ALWAYS_PREPARED,
    GRANTED
  }

  public record Selection(String classKey, String spellKey, Source source) {
    public boolean castable() {
      return source != Source.SPELLBOOK;
    }
  }
}
