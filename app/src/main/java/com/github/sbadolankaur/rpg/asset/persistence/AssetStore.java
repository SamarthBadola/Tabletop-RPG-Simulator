package com.github.sbadolankaur.rpg.asset.persistence;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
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
        try {
          Files.write(temporary, bytes, StandardOpenOption.TRUNCATE_EXISTING);
          Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (FileAlreadyExistsException alreadySaved) {
          // Another upload published these same content-addressed bytes.
        } finally {
          Files.deleteIfExists(temporary);
        }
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
        .query(AssetStore::asset)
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

  public Optional<UUID> characterOwner(UUID campaign, UUID character) {
    return jdbc.sql("SELECT owner_id FROM player_character WHERE campaign_id = ? AND id = ?")
        .params(campaign, character)
        .query(UUID.class)
        .optional();
  }

  public void setPortrait(UUID campaign, UUID character, String hash) {
    jdbc.sql(
            "UPDATE player_character SET portrait_asset_id = :hash WHERE campaign_id = :campaign AND id = :character")
        .param("hash", hash, java.sql.Types.VARCHAR)
        .param("campaign", campaign)
        .param("character", character)
        .update();
  }

  public Optional<Asset> portrait(UUID campaign, UUID character) {
    return jdbc.sql(
            """
        SELECT a.content_hash, a.kind, a.media_type, a.size_bytes, a.width_px, a.height_px
        FROM player_character c JOIN asset a
          ON a.campaign_id = c.campaign_id AND a.content_hash = c.portrait_asset_id
        WHERE c.campaign_id = ? AND c.id = ?
        """)
        .params(campaign, character)
        .query(AssetStore::asset)
        .optional();
  }

  public boolean isMonsterImage(UUID campaign, String hash) {
    return jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM monster_image WHERE campaign_id = ? AND content_hash = ?)")
        .params(campaign, hash)
        .query(Boolean.class)
        .single();
  }

  public boolean visiblePortrait(UUID campaign, UUID viewer, boolean dm, String hash) {
    return jdbc.sql(
            """
        SELECT EXISTS (SELECT 1 FROM player_character
          WHERE campaign_id = ? AND portrait_asset_id = ? AND (? OR owner_id = ?))
        """)
        .params(campaign, hash, dm, viewer)
        .query(Boolean.class)
        .single();
  }

  public java.util.Map<UUID, String> encounterImages(UUID campaign, UUID encounter) {
    return jdbc
        .sql(
            """
        SELECT b.id, COALESCE(c.portrait_asset_id, m.content_hash)
        FROM combatant b JOIN encounter e ON e.id = b.encounter_id
        LEFT JOIN player_character c ON c.campaign_id = e.campaign_id AND c.id = b.character_id
        LEFT JOIN monster_image m ON m.campaign_id = e.campaign_id AND m.monster_key = b.monster_key
        WHERE e.campaign_id = ? AND e.id = ?
          AND (c.portrait_asset_id IS NOT NULL OR m.content_hash IS NOT NULL)
        """)
        .params(campaign, encounter)
        .query((row, index) -> java.util.Map.entry(row.getObject(1, UUID.class), row.getString(2)))
        .list()
        .stream()
        .collect(
            java.util.stream.Collectors.toUnmodifiableMap(
                java.util.Map.Entry::getKey, java.util.Map.Entry::getValue));
  }

  private static Asset asset(java.sql.ResultSet row, int index) throws java.sql.SQLException {
    return new Asset(
        row.getString(1),
        row.getString(2),
        row.getString(3),
        row.getLong(4),
        row.getInt(5),
        row.getInt(6));
  }

  private Path path(String hash) {
    if (!hash.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Not a content hash");
    return directory.resolve(hash);
  }
}
