package com.github.sbadolankaur.rpg.encounter.persistence;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.CostGrid;
import java.util.ArrayList;
import java.util.List;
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
    DIFFICULT
  }

  public record Mark(Cell cell, Terrain terrain) {}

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
        SELECT cell_column, cell_row, terrain FROM map_cell
        WHERE map_id = ? AND confirmed ORDER BY cell_row, cell_column
        """)
        .param(id)
        .query(
            (row, index) ->
                new Mark(new Cell(row.getInt(1), row.getInt(2)), Terrain.valueOf(row.getString(3))))
        .list();
  }

  public CostGrid terrain(Grid grid) {
    return terrain(grid, markings(grid.id()));
  }

  public static CostGrid terrain(Grid grid, List<Mark> marks) {
    var data = new char[grid.rows()][grid.columns()];
    for (char[] row : data) java.util.Arrays.fill(row, '1');
    for (var mark : marks) {
      data[mark.cell().row()][mark.cell().column()] =
          mark.terrain() == Terrain.OBSTACLE ? '0' : '2';
    }
    var rows = new ArrayList<String>(data.length);
    for (char[] row : data) rows.add(new String(row));
    return new CostGrid(rows);
  }

  public void mark(UUID id, List<Cell> erase, List<Cell> obstacles, List<Cell> difficult) {
    if (!erase.isEmpty())
      jdbc.sql(
              """
          DELETE FROM map_cell AS old
          USING jsonb_to_recordset(?::jsonb) AS square("column" integer, "row" integer)
          WHERE old.map_id = ? AND old.cell_column = square."column" AND old.cell_row = square."row"
          """)
          .params(json.writeValueAsString(erase), id)
          .update();
    set(id, obstacles, Terrain.OBSTACLE);
    set(id, difficult, Terrain.DIFFICULT);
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
          DO UPDATE SET terrain = EXCLUDED.terrain, confirmed = true
          """)
        .params(id, terrain.name(), json.writeValueAsString(cells))
        .update();
  }
}
