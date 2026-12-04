package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice.Point;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SpellLightStore {
  private final JdbcClient jdbc;

  SpellLightStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public record Effect(
      UUID id,
      UUID casterId,
      UUID itemId,
      UUID mapId,
      Point point,
      String spellKey,
      int slot,
      int brightFeet,
      int dimFeet,
      int darkFeet,
      boolean sunlit,
      Integer dispelThroughLevel,
      long endsAt) {}

  public List<Effect> active(UUID campaign, long seconds) {
    return jdbc.sql(
            """
            SELECT id, caster_id, item_id, map_id, point_x, point_y, spell_key, slot,
                   bright_feet, dim_feet, dark_feet, sunlit, dispel_through_level, ends_at
            FROM spell_light WHERE campaign_id = ? AND ends_at > ? ORDER BY id
            """)
        .params(campaign, seconds)
        .query(
            (row, index) ->
                new Effect(
                    row.getObject(1, UUID.class),
                    row.getObject(2, UUID.class),
                    row.getObject(3, UUID.class),
                    row.getObject(4, UUID.class),
                    row.getObject(5) == null ? null : new Point(row.getInt(5), row.getInt(6)),
                    row.getString(7),
                    row.getInt(8),
                    row.getInt(9),
                    row.getInt(10),
                    row.getInt(11),
                    row.getBoolean(12),
                    row.getObject(13) instanceof Number level
                        ? Math.toIntExact(level.longValue())
                        : null,
                    row.getLong(14)))
        .list();
  }

  public void add(UUID campaign, Effect effect) {
    var point = effect.point();
    jdbc.sql(
            """
            INSERT INTO spell_light
              (id, campaign_id, caster_id, item_id, map_id, point_x, point_y, spell_key, slot,
               bright_feet, dim_feet, dark_feet, sunlit, dispel_through_level, ends_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .params(
            effect.id(),
            campaign,
            effect.casterId(),
            effect.itemId(),
            effect.mapId(),
            point == null ? null : point.x(),
            point == null ? null : point.y(),
            effect.spellKey(),
            effect.slot(),
            effect.brightFeet(),
            effect.dimFeet(),
            effect.darkFeet(),
            effect.sunlit(),
            effect.dispelThroughLevel(),
            effect.endsAt())
        .update();
  }

  public boolean remove(UUID campaign, UUID id) {
    return jdbc.sql("DELETE FROM spell_light WHERE campaign_id = ? AND id = ?")
            .params(campaign, id)
            .update()
        == 1;
  }

  public boolean expire(UUID campaign, long seconds) {
    return jdbc.sql("DELETE FROM spell_light WHERE campaign_id = ? AND ends_at <= ?")
            .params(campaign, seconds)
            .update()
        > 0;
  }
}
