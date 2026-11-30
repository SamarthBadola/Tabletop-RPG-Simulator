package com.github.sbadolankaur.rpg.asset.persistence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Asset records in the database and their bytes in files on the data volume, outside the web root.
 */
@Repository
public class AssetStore {
  public record Asset(
      String contentHash, String kind, String mediaType, long sizeBytes, int width, int height) {}

  private final JdbcClient jdbc;
  private final Path directory;

  AssetStore(JdbcClient jdbc, @Value("${app.asset-dir}") String directory) {
    this.jdbc = jdbc;
    this.directory = Path.of(directory).toAbsolutePath().normalize();
  }

  /** Writes the file by its hash, then records it. The same bytes twice are one file. */
  public void save(UUID campaign, Asset asset, byte[] bytes) {
    try {
      Files.createDirectories(directory);
      Path target = path(asset.contentHash());
      if (!Files.exists(target)) {
        Path temporary = Files.createTempFile(directory, "upload-", ".tmp");
        Files.write(temporary, bytes, StandardOpenOption.TRUNCATE_EXISTING);
        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
      }
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
    jdbc.sql(
            """
            INSERT INTO asset (campaign_id, content_hash, kind, media_type, size_bytes, width_px, height_px, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (campaign_id, content_hash) DO NOTHING
            """)
        .params(
            campaign,
            asset.contentHash(),
            asset.kind(),
            asset.mediaType(),
            asset.sizeBytes(),
            asset.width(),
            asset.height(),
            OffsetDateTime.now(ZoneOffset.UTC))
        .update();
  }

  public Optional<Asset> find(UUID campaign, String hash) {
    return jdbc.sql(
            """
            SELECT content_hash, kind, media_type, size_bytes, width_px, height_px
            FROM asset WHERE campaign_id = ? AND content_hash = ?
            """)
        .params(campaign, hash)
        .query(
            (row, index) ->
                new Asset(
                    row.getString(1),
                    row.getString(2),
                    row.getString(3),
                    row.getLong(4),
                    row.getInt(5),
                    row.getInt(6)))
        .optional();
  }

  public byte[] read(String hash) {
    try {
      return Files.readAllBytes(path(hash));
    } catch (IOException failure) {
      throw new UncheckedIOException(failure);
    }
  }

  public void map(UUID campaign, String monsterKey, String hash) {
    jdbc.sql(
            """
            INSERT INTO monster_image (campaign_id, monster_key, content_hash) VALUES (?, ?, ?)
            ON CONFLICT (campaign_id, monster_key) DO UPDATE SET content_hash = EXCLUDED.content_hash
            """)
        .params(campaign, monsterKey, hash)
        .update();
  }

  public boolean unmap(UUID campaign, String monsterKey) {
    return jdbc.sql("DELETE FROM monster_image WHERE campaign_id = ? AND monster_key = ?")
            .params(campaign, monsterKey)
            .update()
        > 0;
  }

  public Optional<String> mapped(UUID campaign, String monsterKey) {
    return jdbc.sql(
            "SELECT content_hash FROM monster_image WHERE campaign_id = ? AND monster_key = ?")
        .params(campaign, monsterKey)
        .query(String.class)
        .optional();
  }

  private Path path(String hash) {
    if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Not a content hash");
    return directory.resolve(hash);
  }
}
