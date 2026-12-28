package com.github.sbadolankaur.rpg.content;

import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.platform.BoundedZip;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.support.SqlBinaryValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PackLifecycle {
  private static final BoundedZip.Limits ZIP_LIMITS =
      new BoundedZip.Limits(
          PackLimits.ZIP_BYTES,
          PackLimits.PACK_BYTES,
          PackLimits.PACK_FILES,
          PackLimits.PATH_LENGTH,
          PackLimits.ENTRY_RATIO);
  private final ContentPacks packs;
  private final PackLoader loader;
  private final JdbcClient jdbc;

  PackLifecycle(ContentPacks packs, PackLoader loader, JdbcClient jdbc) {
    this.packs = packs;
    this.loader = loader;
    this.jdbc = jdbc;
  }

  public int maximumBytes() {
    return PackLimits.ZIP_BYTES;
  }

  @Transactional
  public UUID install(UUID actor, byte[] archive) {
    return install(actor, readArchive(archive), archive);
  }

  @Transactional
  public UUID install(UUID actor, Path archive) {
    var entries = readArchive(() -> BoundedZip.read(archive, ZIP_LIMITS, PackInput::fileLimit));
    try (var stream = Files.newInputStream(archive)) {
      return install(actor, entries, new SqlBinaryValue(stream, Files.size(archive)));
    } catch (IOException failure) {
      throw new java.io.UncheckedIOException(failure);
    }
  }

  private UUID install(UUID actor, Map<String, byte[]> entries, Object archive) {
    List<ContentPack> available =
        jdbc
            .sql("SELECT hash FROM content_pack WHERE state = 'loaded' ORDER BY loaded_at, id")
            .query(String.class)
            .list()
            .stream()
            .map(packs::readPack)
            .toList();
    var pack = loader.load(entries, false, available);
    UUID id = packs.install(pack, actor);
    if (!BundledContent.PACK_KEY.equals(pack.key())) {
      jdbc.sql(
              """
          INSERT INTO content_pack_archive(pack_id, bytes) VALUES (?, ?)
          ON CONFLICT (pack_id) DO NOTHING
          """)
          .params(id, archive)
          .update();
    }
    return id;
  }

  static Map<String, byte[]> readArchive(byte[] archive) {
    return readArchive(() -> BoundedZip.read(archive, ZIP_LIMITS, PackInput::fileLimit));
  }

  private static Map<String, byte[]> readArchive(Supplier<Map<String, byte[]>> read) {
    Map<String, byte[]> entries;
    try {
      entries = read.get();
    } catch (BoundedZip.Invalid invalid) {
      throw new ContentInvalid(
          List.of(
              new ContentFinding(
                  "",
                  "",
                  "CS-SEC-001",
                  switch (invalid.getMessage()) {
                    case "compression-ratio" -> "The ZIP exceeds the compression ratio limit";
                    case "size" -> "The ZIP exceeds a size or file count limit";
                    default -> "The ZIP contains an invalid or unsupported entry";
                  })));
    }
    for (var entry : entries.values())
      if (entry.length >= 4 && entry[0] == 'P' && entry[1] == 'K' && entry[2] == 3 && entry[3] == 4)
        throw new ContentInvalid(
            List.of(
                new ContentFinding("", "", "CS-SEC-002", "Nested ZIP archives are not supported")));
    return entries;
  }

  public void recordUpload(
      UUID campaign, UUID actor, String hash, String outcome, Map<String, ?> report) {
    var now = java.time.Instant.now();
    jdbc.sql(
            """
        INSERT INTO content_import_log(id, campaign_id, actor_id, archive_hash, outcome, report, created_at)
        VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
        """)
        .params(
            com.github.sbadolankaur.rpg.platform.ServerIds.at(now),
            campaign,
            actor,
            hash,
            outcome,
            PackJson.MAPPER.writeValueAsString(report),
            java.time.OffsetDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
        .update();
  }

  public List<Version> list(UUID campaign) {
    return jdbc.sql(
            """
        SELECT p.id, p.pack_key, p.manifest->>'name' AS name, p.version, p.state,
            (cp.pack_id IS NOT NULL) AS enabled
        FROM content_pack p LEFT JOIN campaign_pack cp ON cp.pack_id = p.id AND cp.campaign_id = ?
        WHERE p.state = 'loaded' OR cp.pack_id IS NOT NULL
        ORDER BY p.pack_key, p.loaded_at DESC, p.id
        """)
        .param(campaign)
        .query(
            (row, index) ->
                new Version(
                    row.getObject("id", UUID.class),
                    row.getString("pack_key"),
                    row.getString("name"),
                    row.getString("version"),
                    row.getBoolean("enabled")))
        .list();
  }

  public java.util.Optional<Review> review(UUID campaign, UUID id, Action action) {
    var version = list(campaign).stream().filter(v -> v.id().equals(id)).findFirst();
    if (version.isEmpty()) return java.util.Optional.empty();
    var selected = version.get();
    var hash =
        jdbc.sql("SELECT hash FROM content_pack WHERE id = ?")
            .param(id)
            .query(String.class)
            .single();
    var before =
        jdbc.sql(
                """
        SELECT p.hash FROM campaign_pack cp JOIN content_pack p ON p.id = cp.pack_id
        WHERE cp.campaign_id = ? ORDER BY cp.position
        """)
            .param(campaign)
            .query(String.class)
            .list();
    var groups = new TreeMap<String, List<String>>();
    var blockers = new ArrayList<String>();
    switch (action) {
      case ENABLE -> {
        if (selected.enabled()) blockers.add("This version is already enabled");
        var loaded = before.stream().map(packs::readPack).toList();
        var offered = packs.readPack(hash);
        if (loaded.stream().anyMatch(pack -> pack.key().equals(selected.key())))
          blockers.add("Another version of this pack is enabled");
        if (blockers.isEmpty()) {
          var next = new ArrayList<>(loaded);
          next.add(offered);
          try {
            var resolved = ContentResolution.resolve(packs.revalidate(next));
            var baseline = packs.openPinned(before);
            group(
                groups,
                "overrides",
                offered.definitions().stream()
                    .map(com.github.sbadolankaur.rpg.engine.content.Definition::overrides)
                    .filter(java.util.Objects::nonNull)
                    .sorted()
                    .toList());
            for (String label : List.of("Same name: ", "Shadowed: ")) {
              group(
                  groups,
                  label.startsWith("Same") ? "same-name" : "shadows",
                  resolved.warnings().stream()
                      .filter(
                          warning ->
                              warning.startsWith(label) && !baseline.warnings().contains(warning))
                      .map(warning -> warning.substring(label.length()))
                      .sorted()
                      .toList());
            }
            var warnings =
                jdbc.sql("SELECT warnings::text FROM content_pack WHERE id = ?")
                    .param(id)
                    .query(String.class)
                    .single();
            group(
                groups,
                "warnings",
                PackJson.parse(warnings)
                    .valueStream()
                    .map(row -> row.path("message").asString())
                    .sorted()
                    .toList());
          } catch (ContentInvalid invalid) {
            invalid.findings().stream()
                .map(ContentFinding::message)
                .distinct()
                .limit(100)
                .forEach(blockers::add);
          }
        }
      }
      case DISABLE -> {
        if (!selected.enabled()) blockers.add("This version is already disabled");
        var remaining =
            before.stream().filter(current -> !current.equals(hash)).map(packs::readPack).toList();
        for (var pack : remaining) {
          if (PackJson.parse(pack.manifestJson())
              .path("dependencies")
              .valueStream()
              .anyMatch(dependency -> dependency.path("id").asString().equals(selected.key())))
            blockers.add(pack.key() + " depends on this pack");
        }
        if (blockers.isEmpty()) {
          var baseline = packs.openPinned(before);
          var next = ContentResolution.resolve(packs.revalidate(remaining));
          var removed =
              baseline.index().keySet().stream()
                  .filter(key -> !next.index().containsKey(key))
                  .map(ContentSet.Key::key)
                  .distinct()
                  .sorted()
                  .toList();
          group(groups, "removals", removed);
          var used = packs.references(campaign);
          for (String reference : removed) if (used.contains(reference)) blockers.add(reference);
        }
      }
      case DELETE -> {
        if (BundledContent.PACK_KEY.equals(selected.key())) blockers.add("This is the bundled SRD");
        for (var use :
            Map.of(
                    "campaign_pack",
                    "A campaign enables this version",
                    "campaign_checkpoint_pack",
                    "A checkpoint records this version",
                    "content_pack_dependency",
                    "Another installed pack depends on this version")
                .entrySet()
                .stream()
                .sorted(Map.Entry.comparingByKey())
                .toList()) {
          String column =
              "content_pack_dependency".equals(use.getKey()) ? "dependency_id" : "pack_id";
          if (jdbc.sql(
                  "SELECT EXISTS (SELECT 1 FROM " + use.getKey() + " WHERE " + column + " = ?)")
              .param(id)
              .query(Boolean.class)
              .single()) blockers.add(use.getValue());
        }
      }
    }
    String reviewHash =
        PackJson.hash(
            PackJson.MAPPER.writeValueAsString(
                List.of(campaign, id, action, hash, before, groups, blockers)));
    return java.util.Optional.of(
        new Review(selected, action, Map.copyOf(groups), List.copyOf(blockers), reviewHash));
  }

  public boolean apply(UUID campaign, UUID actor, Review review) {
    UUID id = review.pack().id();
    return switch (review.action()) {
      case ENABLE ->
          jdbc.sql(
                      """
          INSERT INTO campaign_pack (campaign_id, pack_id, pack_key, position, enabled_by)
          VALUES (:campaign, :id, :key,
            (SELECT COALESCE(MAX(position), -1) + 1 FROM campaign_pack WHERE campaign_id = :campaign), :actor)
          """)
                  .param("campaign", campaign)
                  .param("id", id)
                  .param("key", review.pack().key())
                  .param("actor", actor)
                  .update()
              == 1;
      case DISABLE ->
          jdbc.sql("DELETE FROM campaign_pack WHERE campaign_id = ? AND pack_id = ?")
                  .params(campaign, id)
                  .update()
              == 1;
      case DELETE -> jdbc.sql("DELETE FROM content_pack WHERE id = ?").param(id).update() == 1;
    };
  }

  private static void group(Map<String, List<String>> groups, String key, List<String> items) {
    if (!items.isEmpty()) groups.put(key, List.copyOf(items));
  }

  public enum Action {
    ENABLE,
    DISABLE,
    DELETE
  }

  public record Version(UUID id, String key, String name, String version, boolean enabled) {}

  public record Review(
      Version pack,
      Action action,
      Map<String, List<String>> groups,
      List<String> blockers,
      String hash) {}
}
