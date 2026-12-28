package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.CostGrid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class BattleMapStore {
  private final JdbcClient jdbc;

  private final JsonMapper json;

  BattleMapStore(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  public record Grid(
      UUID id,
      String name,
      int columns,
      int rows,
      int squareSizePx,
      String backgroundAssetId,
      long version) {
    public boolean contains(Cell cell) {
      return cell.column() >= 0 && cell.column() < columns && cell.row() >= 0 && cell.row() < rows;
    }
  }

  public enum Terrain {
    OBSTACLE,
    DIFFICULT,
    CLEAR
  }

  public enum Fog {
    NONE,
    THIN,
    DENSE
  }

  public enum Structure {
    PORTCULLIS(Terrain.OBSTACLE, false, Cover.THREE_QUARTERS),
    ARROW_SLIT(Terrain.OBSTACLE, false, Cover.THREE_QUARTERS),
    LOW_WALL(Terrain.DIFFICULT, false, Cover.HALF),
    DOOR_CLOSED(Terrain.OBSTACLE, true, Cover.TOTAL),
    DOOR_OPEN(Terrain.CLEAR, false, Cover.NONE);

    private final Terrain terrain;
    private final boolean blocksSight;
    private final Cover cover;

    Structure(Terrain terrain, boolean blocksSight, Cover cover) {
      this.terrain = terrain;
      this.blocksSight = blocksSight;
      this.cover = cover;
    }

    public boolean blocksMovement() {
      return terrain == Terrain.OBSTACLE;
    }

    public boolean door() {
      return this == DOOR_CLOSED || this == DOOR_OPEN;
    }
  }

  public record Mark(
      Cell cell,
      Terrain terrain,
      boolean blocksSight,
      Cover cover,
      Structure structure,
      boolean hidden,
      Fog fog) {}

  public boolean hasTrigger(UUID map, List<Cell> obstacles) {
    if (obstacles.isEmpty()) return false;
    var cells =
        obstacles.stream()
            .map(cell -> "[" + cell.column() + "," + cell.row() + "]")
            .collect(java.util.stream.Collectors.joining(",", "[", "]"));
    return jdbc.sql(
            """
        SELECT EXISTS (
          SELECT 1 FROM map_trigger_cell c, jsonb_array_elements(CAST(:cells AS jsonb)) x
          WHERE c.map_id = :map AND c.column_number = (x->>0)::integer AND c.row_number = (x->>1)::integer)
        """)
        .param("map", map)
        .param("cells", cells)
        .query(Boolean.class)
        .single();
  }

  public record SquareTraits(CostGrid movement, Map<Cell, Mark> markings) {
    public boolean blocksSight(int column, int row) {
      var mark = markings.get(new Cell(column, row));
      return mark != null && mark.blocksSight();
    }

    public Cover cover(int column, int row) {
      var mark = markings.get(new Cell(column, row));
      return mark == null ? Cover.NONE : mark.cover();
    }
  }

  public List<Grid> list(UUID campaign) {
    return jdbc.sql(
            """
        SELECT id, name, columns, rows, square_size_px, background_asset_id, version
        FROM battle_map WHERE campaign_id = ? AND state = 'READY' ORDER BY name, id
        """)
        .param(campaign)
        .query(Grid.class)
        .list();
  }

  public Optional<Grid> find(UUID campaign, UUID id) {
    return jdbc.sql(
            """
        SELECT id, name, columns, rows, square_size_px, background_asset_id, version
        FROM battle_map WHERE campaign_id = ? AND id = ?
        """)
        .params(campaign, id)
        .query(Grid.class)
        .optional();
  }

  public Optional<Grid> ready(UUID campaign, UUID id) {
    return jdbc.sql(
            """
        SELECT id, name, columns, rows, square_size_px, background_asset_id, version
        FROM battle_map WHERE campaign_id = ? AND id = ? AND state = 'READY'
        """)
        .params(campaign, id)
        .query(Grid.class)
        .optional();
  }

  public void create(UUID campaign, UUID id, String name, int columns, int rows, int squareSizePx) {
    jdbc.sql(
            """
        INSERT INTO battle_map (id, campaign_id, name, columns, rows, square_size_px, state)
        VALUES (?, ?, ?, ?, ?, ?, 'READY')
        """)
        .params(id, campaign, name, columns, rows, squareSizePx)
        .update();
  }

  public List<Mark> markings(UUID id) {
    return jdbc.sql(
            """
        SELECT cell_column, cell_row, terrain, structure, hidden, coalesce(fog, 'NONE') AS fog,
               coalesce(blocks_sight, terrain = 'OBSTACLE') AS blocks_sight,
               coalesce(cover, CASE WHEN terrain = 'OBSTACLE' THEN 'TOTAL' ELSE 'NONE' END) AS cover
        FROM map_cell WHERE map_id = ? AND confirmed ORDER BY cell_row, cell_column
        """)
        .param(id)
        .query(
            (row, index) -> {
              String structure = row.getString("structure");
              return new Mark(
                  new Cell(row.getInt(1), row.getInt(2)),
                  Terrain.valueOf(row.getString("terrain")),
                  row.getBoolean("blocks_sight"),
                  Cover.valueOf(row.getString("cover")),
                  structure == null ? null : Structure.valueOf(structure),
                  row.getBoolean("hidden"),
                  Fog.valueOf(row.getString("fog")));
            })
        .list();
  }

  public SquareTraits squareTraits(Grid grid) {
    var marks = markings(grid.id());
    var index = new HashMap<Cell, Mark>();
    for (var mark : marks) index.put(mark.cell(), mark);
    return new SquareTraits(terrain(grid, marks), Map.copyOf(index));
  }

  private static CostGrid terrain(Grid grid, List<Mark> marks) {
    var data = new char[grid.rows()][grid.columns()];
    for (char[] row : data) java.util.Arrays.fill(row, '1');
    for (var mark : marks) {
      data[mark.cell().row()][mark.cell().column()] =
          switch (mark.terrain()) {
            case OBSTACLE -> '0';
            case DIFFICULT -> '2';
            case CLEAR -> '1';
          };
    }
    var rows = new ArrayList<String>(data.length);
    for (char[] row : data) rows.add(new String(row));
    return new CostGrid(rows);
  }

  public void mark(UUID id, List<Cell> erase, List<Cell> obstacles, List<Cell> difficult) {
    if (!erase.isEmpty())
      jdbc.sql(
              """
          WITH squares AS (
              SELECT * FROM jsonb_to_recordset(?::jsonb) AS square("column" integer, "row" integer)
          ), deleted AS (
              DELETE FROM map_cell AS old USING squares
              WHERE old.map_id = ? AND old.fog IS NULL
                AND old.cell_column = squares."column" AND old.cell_row = squares."row"
          )
          UPDATE map_cell AS old
          SET terrain = 'CLEAR', structure = NULL, blocks_sight = NULL, cover = NULL, hidden = false
          FROM squares
          WHERE old.map_id = ? AND old.fog IS NOT NULL
            AND old.cell_column = squares."column" AND old.cell_row = squares."row"
          """)
          .params(json.writeValueAsString(erase), id, id)
          .update();
    set(id, obstacles, Terrain.OBSTACLE);
    set(id, difficult, Terrain.DIFFICULT);
  }

  public void structure(UUID id, Cell cell, Structure structure, Boolean hidden) {
    jdbc.sql(
            """
          INSERT INTO map_cell
              (map_id, cell_column, cell_row, terrain, confirmed, structure, blocks_sight, cover, hidden)
          VALUES (?, ?, ?, ?, true, ?, ?, ?, coalesce(?::boolean, false))
          ON CONFLICT (map_id, cell_row, cell_column) DO UPDATE SET
              terrain = EXCLUDED.terrain, confirmed = true, structure = EXCLUDED.structure,
              blocks_sight = EXCLUDED.blocks_sight, cover = EXCLUDED.cover,
              hidden = EXCLUDED.structure IN ('DOOR_OPEN', 'DOOR_CLOSED')
                  AND coalesce(?::boolean, map_cell.hidden)
          """)
        .params(
            id,
            cell.column(),
            cell.row(),
            structure.terrain.name(),
            structure.name(),
            structure.blocksSight,
            structure.cover.name(),
            hidden,
            hidden)
        .update();
  }

  public void fog(UUID id, Cell cell, Fog fog) {
    if (fog == Fog.NONE) {
      jdbc.sql(
              "UPDATE map_cell SET fog = NULL WHERE map_id = ? AND cell_column = ? AND cell_row = ?")
          .params(id, cell.column(), cell.row())
          .update();
      return;
    }
    jdbc.sql(
            """
            INSERT INTO map_cell (map_id, cell_column, cell_row, terrain, confirmed, fog)
            VALUES (?, ?, ?, 'CLEAR', true, ?)
            ON CONFLICT (map_id, cell_row, cell_column)
            DO UPDATE SET confirmed = true, fog = EXCLUDED.fog
            """)
        .params(id, cell.column(), cell.row(), fog.name())
        .update();
  }

  public void bumpVersion(UUID id) {
    jdbc.sql("UPDATE battle_map SET version = version + 1 WHERE id = ?").param(id).update();
    jdbc.sql("UPDATE encounter SET version = version + 1 WHERE map_id = ? AND state <> 'FINISHED'")
        .param(id)
        .update();
  }

  private void set(UUID id, List<Cell> cells, Terrain terrain) {
    if (cells.isEmpty()) return;
    jdbc.sql(
            """
          INSERT INTO map_cell (map_id, cell_column, cell_row, terrain, confirmed)
          SELECT ?, square."column", square."row", ?, true
          FROM jsonb_to_recordset(?::jsonb) AS square("column" integer, "row" integer)
          ON CONFLICT (map_id, cell_row, cell_column)
          DO UPDATE SET terrain = EXCLUDED.terrain, confirmed = true, structure = NULL,
                        blocks_sight = NULL, cover = NULL, hidden = false
          """)
        .params(id, terrain.name(), json.writeValueAsString(cells))
        .update();
  }
}
