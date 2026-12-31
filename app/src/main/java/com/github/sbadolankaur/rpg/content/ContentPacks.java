package com.github.sbadolankaur.rpg.content;

import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContentPacks {
  private static final int CACHE_ENTRIES = 64;
  private final JdbcClient jdbc;
  private final PackLoader loader;
  private final Map<List<String>, ContentSet> cache = new LinkedHashMap<>(16, 0.75f, true);

  ContentPacks(JdbcClient jdbc, PackLoader loader) {
    this.jdbc = jdbc;
    this.loader = loader;
  }

  @Transactional
  public void seed(ContentPack bundled) {
    var inserted = insertVersion(bundled, null);
    if (inserted.isEmpty()) return;
    // Seed installation is atomic with backfilling campaigns created before Step 5.
    jdbc.sql(
            """
        INSERT INTO campaign_pack(campaign_id, pack_id, pack_key, position)
        SELECT c.id, ?, ?, 0 FROM campaign c
        WHERE NOT EXISTS (SELECT 1 FROM campaign_pack p WHERE p.campaign_id = c.id)
        """)
        .params(inserted.get(), bundled.key())
        .update();
  }

  UUID install(ContentPack pack, UUID actor) {
    return insertVersion(pack, actor)
        .orElseGet(
            () ->
                jdbc.sql("SELECT id FROM content_pack WHERE pack_key = ? AND version = ?")
                    .params(pack.key(), pack.version())
                    .query(UUID.class)
                    .single());
  }

  private java.util.Optional<UUID> insertVersion(ContentPack bundled, UUID actor) {
    UUID packId = ServerIds.at(Instant.now());
    var inserted =
        jdbc.sql(
                """
        INSERT INTO content_pack(id, pack_key, version, hash, ruleset, manifest, notice, warnings, loaded_by)
        VALUES (?, ?, ?, ?, ?, CAST(? AS JSONB), ?, CAST(? AS JSONB), ?)
        ON CONFLICT (pack_key, version) DO NOTHING
        RETURNING id
        """)
            .params(
                packId,
                bundled.key(),
                bundled.version(),
                bundled.hash(),
                bundled.ruleset(),
                bundled.manifestJson(),
                bundled.notice(),
                PackJson.MAPPER.writeValueAsString(bundled.warnings()),
                actor)
            .query(UUID.class)
            .optional();
    if (inserted.isEmpty()) {
      String installed =
          jdbc.sql("SELECT hash FROM content_pack WHERE pack_key = ? AND version = ?")
              .params(bundled.key(), bundled.version())
              .query(String.class)
              .single();
      if (!installed.equals(bundled.hash())) {
        if (actor != null)
          throw new ContentInvalid(
              List.of(
                  new ContentFinding(
                      "manifest.json",
                      "/version",
                      "CS-PKG-019",
                      "The installed version has a different hash")));
        throw new IllegalStateException(
            "Bundled SRD 5.1 "
                + bundled.version()
                + " differs from the installed hash. Publish the changed pack under a new version.");
      }
      return java.util.Optional.empty();
    }
    for (Definition definition : bundled.definitions()) {
      jdbc.sql(
              """
          INSERT INTO content_definition
              (id, pack_id, kind, key, name, ruleset, license, hash, overrides, body, loaded_by)
          VALUES (:id,:pack,:kind,:key,:name,:ruleset,:license,:hash,:overrides,CAST(:body AS JSONB),:actor)
          """)
          .param("id", ServerIds.at(Instant.now()))
          .param("pack", packId)
          .param("kind", definition.kind())
          .param("key", definition.key())
          .param("name", definition.name())
          .param("ruleset", bundled.ruleset())
          .param("license", bundled.license())
          .param("hash", definition.hash())
          .param("overrides", definition.overrides())
          .param("body", PackJson.MAPPER.writeValueAsString(definition.fields()))
          .param("actor", actor)
          .update();
    }
    for (String dependency : bundled.dependencyHashes()) {
      jdbc.sql(
              """
          INSERT INTO content_pack_dependency (pack_id, dependency_id, loaded_by)
          SELECT ?, id, ? FROM content_pack WHERE hash = ?
          """)
          .params(packId, actor, dependency)
          .update();
    }
    return java.util.Optional.of(packId);
  }

  public void enableSeed(UUID campaign, UUID actor) {
    int added =
        jdbc.sql(
                """
        INSERT INTO campaign_pack (campaign_id, pack_id, pack_key, position, enabled_by)
        SELECT ?, id, pack_key, 0, ? FROM content_pack
        WHERE pack_key = ? AND version = ?
        """)
            .params(campaign, actor, BundledContent.PACK_KEY, BundledContent.VERSION)
            .update();
    if (added != 1) throw new IllegalStateException("The bundled SRD pack was not seeded");
  }

  public String notice() {
    return jdbc.sql(
            """
        SELECT notice FROM content_pack WHERE pack_key = ? AND version = ?
        """)
        .params(BundledContent.PACK_KEY, BundledContent.VERSION)
        .query(String.class)
        .single();
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public ContentSet open(UUID campaign) {
    var hashes =
        List.copyOf(
            jdbc.sql(
                    """
        SELECT p.hash FROM content_pack p JOIN campaign_pack cp ON cp.pack_id = p.id
        WHERE cp.campaign_id = ? ORDER BY cp.position
        """)
                .param(campaign)
                .query(String.class)
                .list());
    return openPinned(hashes);
  }

  /** Opens immutable pack versions recorded by a resumable action. */
  public ContentSet openPinned(List<String> hashes) {
    synchronized (cache) {
      var available = cache.get(hashes);
      if (available != null) return available;
    }
    var snapshot =
        ContentResolution.resolve(revalidate(hashes.stream().map(this::readPack).toList()));
    synchronized (cache) {
      var result = cache.computeIfAbsent(hashes, ignored -> snapshot);
      if (cache.size() > CACHE_ENTRIES) cache.remove(cache.keySet().iterator().next());
      return result;
    }
  }

  List<ContentPack> revalidate(List<ContentPack> ordered) {
    var result = new java.util.ArrayList<ContentPack>();
    var hashes = new java.util.HashSet<String>();
    for (var candidate : ordered) {
      ContentPack validated = candidate;
      if (!hashes.containsAll(candidate.dependencyHashes())) {
        byte[] archive =
            jdbc.sql(
                    """
            SELECT a.bytes FROM content_pack_archive a JOIN content_pack p ON p.id = a.pack_id
            WHERE p.hash = ?
            """)
                .param(candidate.hash())
                .query(byte[].class)
                .optional()
                .orElseThrow(() -> dependencyUnavailable(candidate));
        var checked = loader.load(PackLifecycle.readArchive(archive), false, result);
        if (!candidate.hash().equals(checked.hash())) throw dependencyUnavailable(candidate);
        validated = checked;
      }
      result.add(validated);
      hashes.add(candidate.hash());
    }
    return List.copyOf(result);
  }

  private static ContentInvalid dependencyUnavailable(ContentPack pack) {
    return new ContentInvalid(
        List.of(
            new ContentFinding(
                "manifest.json",
                "/dependencies",
                "CS-OVR-005",
                "Cannot revalidate dependencies for " + pack.key() + " " + pack.version())));
  }

  public List<SrdVersion> bundledVersions(UUID campaign) {
    return jdbc.sql(
            """
        SELECT p.id, p.version, p.hash, EXISTS (
          SELECT 1 FROM campaign_pack cp WHERE cp.campaign_id = ? AND cp.pack_id = p.id
        ) AS enabled
        FROM content_pack p WHERE p.pack_key = ? ORDER BY p.loaded_at DESC, p.id DESC
        """)
        .params(campaign, BundledContent.PACK_KEY)
        .query(
            (row, index) ->
                new SrdVersion(
                    row.getObject(1, UUID.class),
                    row.getString(2),
                    row.getString(3),
                    row.getBoolean(4)))
        .list();
  }

  public java.util.Optional<PackDetail> bundledDetail(UUID pack) {
    return jdbc.sql(
            """
        SELECT p.version, p.manifest->>'name', p.manifest->>'description', p.notice, p.warnings::text,
               count(*) FILTER (WHERE d.kind = 'monster'), count(*) FILTER (WHERE d.kind = 'spell'),
               count(*) FILTER (WHERE d.kind = 'item')
        FROM content_pack AS p LEFT JOIN content_definition AS d ON d.pack_id = p.id
        WHERE p.id = ?
        GROUP BY p.id
        """)
        .param(pack)
        .query(
            (row, index) ->
                new PackDetail(
                    row.getString(1),
                    row.getString(2),
                    row.getString(3),
                    row.getString(4),
                    PackJson.parse(row.getString(5))
                        .valueStream()
                        .map(warning -> warning.path("message").asString())
                        .toList(),
                    row.getLong(6),
                    row.getLong(7),
                    row.getLong(8)))
        .optional();
  }

  public record PackDetail(
      String version,
      String name,
      String description,
      String attribution,
      List<String> warnings,
      long monsters,
      long spells,
      long items) {}

  public String currentBundledVersion() {
    return BundledContent.VERSION;
  }

  public java.util.Optional<UpgradeReview> reviewUpgrade(
      UUID campaign, UUID source, String targetVersion) {
    var key =
        jdbc.sql("SELECT pack_key FROM content_pack WHERE id = ?")
            .param(source)
            .query(String.class)
            .optional();
    if (key.isEmpty()) return java.util.Optional.empty();
    var versions =
        jdbc.sql(
                """
        SELECT p.id, p.version, p.hash, cp.pack_id IS NOT NULL AS enabled
        FROM content_pack p LEFT JOIN campaign_pack cp ON cp.pack_id = p.id AND cp.campaign_id = :campaign
        WHERE p.pack_key = :key AND (p.state = 'loaded' OR cp.pack_id IS NOT NULL)
        """)
            .param("campaign", campaign)
            .param("key", key.get())
            .query(
                (row, index) ->
                    new SrdVersion(
                        row.getObject("id", UUID.class),
                        row.getString("version"),
                        row.getString("hash"),
                        row.getBoolean("enabled")))
            .list();
    var before =
        versions.stream()
            .filter(version -> version.id().equals(source) && version.enabled())
            .findFirst();
    var target =
        versions.stream()
            .filter(
                version ->
                    version.version().equals(targetVersion)
                        && (!key.get().equals(BundledContent.PACK_KEY)
                            || version.version().equals(BundledContent.VERSION))
                        && !version.enabled())
            .findFirst();
    if (before.isEmpty() || target.isEmpty()) return java.util.Optional.empty();
    var from = readPack(before.get().hash());
    var to = readPack(target.get().hash());
    var indexes = new java.util.HashMap<ContentSet.Key, String>();
    to.definitions()
        .forEach(value -> indexes.put(new ContentSet.Key(value.kind(), value.key()), value.hash()));
    var removals = new java.util.ArrayList<String>();
    var changes = new java.util.ArrayList<String>();
    for (var def : from.definitions()) {
      String hash = indexes.get(new ContentSet.Key(def.kind(), def.key()));
      if (hash == null) removals.add(def.key());
      else if (!hash.equals(def.hash())) changes.add(def.key());
    }
    var groups = new java.util.TreeMap<String, List<String>>();
    if (!removals.isEmpty()) groups.put("removals", List.copyOf(removals));
    if (!changes.isEmpty()) groups.put("changed", List.copyOf(changes));
    var blockers = new java.util.ArrayList<String>();
    List<String> active =
        jdbc.sql(
                """
        SELECT p.hash FROM content_pack p JOIN campaign_pack cp ON cp.pack_id = p.id
        WHERE cp.campaign_id = ? ORDER BY cp.position
        """)
            .param(campaign)
            .query(String.class)
            .list();
    try {
      var existing = openPinned(active);
      var ordered =
          active.stream().map(hash -> hash.equals(from.hash()) ? to : readPack(hash)).toList();
      var checked = revalidate(ordered);
      var proposed = ContentResolution.resolve(checked);
      var used = references(campaign);
      existing.index().keySet().stream()
          .filter(
              definition ->
                  !proposed.index().containsKey(definition) && used.contains(definition.key()))
          .map(ContentSet.Key::key)
          .distinct()
          .sorted()
          .forEach(reference -> blockers.add("Campaign state still uses " + reference));
      var rebound = new java.util.ArrayList<String>();
      for (int i = 0; i < checked.size(); i++) {
        if (!ordered.get(i).dependencyHashes().equals(checked.get(i).dependencyHashes()))
          rebound.add(checked.get(i).key());
      }
      if (!rebound.isEmpty()) groups.put("dependencies", List.copyOf(rebound));
      var previousOverrides = overrides(existing);
      var nextOverrides = overrides(proposed);
      var gained =
          nextOverrides.stream().filter(value -> !previousOverrides.contains(value)).toList();
      var lost =
          previousOverrides.stream().filter(value -> !nextOverrides.contains(value)).toList();
      if (!gained.isEmpty()) groups.put("overrides-gained", gained);
      if (!lost.isEmpty()) groups.put("overrides-lost", lost);
    } catch (ContentInvalid invalid) {
      invalid.findings().stream()
          .map(ContentFinding::message)
          .distinct()
          .limit(100)
          .forEach(blockers::add);
    }
    String reviewHash =
        PackJson.hash(
            PackJson.MAPPER.writeValueAsString(
                List.of(
                    campaign,
                    before.get().id(),
                    from.hash(),
                    target.get().id(),
                    to.hash(),
                    active,
                    groups,
                    blockers)));
    return java.util.Optional.of(
        new UpgradeReview(
            source,
            target.get().id(),
            targetVersion,
            reviewHash,
            Map.copyOf(groups),
            List.copyOf(blockers),
            from.hash(),
            to.hash()));
  }

  public boolean applyReviewedUpgrade(UUID campaign, UUID actor, UpgradeReview review) {
    return jdbc.sql(
                """
        UPDATE campaign_pack SET pack_id = ?, enabled_by = ?, enabled_at = CURRENT_TIMESTAMP
        WHERE campaign_id = ? AND pack_id = ?
        """)
            .params(review.target(), actor, campaign, review.source())
            .update()
        == 1;
  }

  private static List<String> overrides(ContentSet content) {
    return content.index().values().stream()
        .filter(value -> value.overrides() != null)
        .map(value -> value.key() + " → " + value.overrides())
        .sorted()
        .toList();
  }

  List<String> references(UUID campaign) {
    return jdbc.sql(
            """
        WITH characters AS (SELECT * FROM player_character WHERE campaign_id = :campaign)
        SELECT species_key FROM characters
        UNION SELECT background_key FROM characters WHERE background_key IS NOT NULL
        UNION SELECT fighting_style_key FROM characters
        UNION SELECT c.class_key FROM pc_class c JOIN characters p ON p.id = c.player_character_id
        UNION SELECT c.subclass_key FROM pc_class c JOIN characters p ON p.id = c.player_character_id WHERE c.subclass_key IS NOT NULL
        UNION SELECT i.item_key FROM inventory_item i JOIN characters p ON p.id = i.player_character_id
        UNION SELECT r.resource_key FROM pc_resource r JOIN characters p ON p.id = r.player_character_id
        UNION SELECT c.condition_key FROM pc_condition c JOIN characters p ON p.id = c.player_character_id
        UNION SELECT a.feat_key FROM pc_asi a JOIN characters p ON p.id = a.player_character_id WHERE a.feat_key IS NOT NULL
        UNION SELECT s.spell_key FROM pc_spell s JOIN characters p ON p.id = s.player_character_id
        UNION SELECT c.monster_key FROM combatant c JOIN encounter e ON e.id = c.encounter_id
            WHERE e.campaign_id = :campaign AND c.monster_key IS NOT NULL
        UNION SELECT monster_key FROM queued_creature WHERE campaign_id = :campaign
        UNION SELECT h.definition_key FROM hazard_instance h JOIN scene s ON s.id = h.scene_id
            WHERE s.campaign_id = :campaign
        UNION SELECT i.item_key FROM inventory_item i LEFT JOIN scene s ON s.id = i.ground_scene_id
            LEFT JOIN encounter e ON e.id = i.ground_encounter_id
            WHERE s.campaign_id = :campaign OR e.campaign_id = :campaign
        """)
        .param("campaign", campaign)
        .query(String.class)
        .list();
  }

  public record SrdVersion(UUID id, String version, String hash, boolean enabled) {}

  public record UpgradeReview(
      UUID source,
      UUID target,
      String targetVersion,
      String hash,
      Map<String, List<String>> groups,
      List<String> blockers,
      String previousHash,
      String nextHash) {}

  ContentPack readPack(String hash) {
    var pack =
        jdbc.sql(
                """
        SELECT id, pack_key, version, ruleset, license, manifest::text, notice
        FROM content_pack WHERE hash = ?
        """)
            .param(hash)
            .query(
                (rs, index) ->
                    new PackRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("pack_key"),
                        rs.getString("version"),
                        rs.getString("ruleset"),
                        rs.getString("license"),
                        rs.getString("manifest"),
                        rs.getString("notice")))
            .single();
    var definitions =
        jdbc.sql(
                """
        SELECT hash, body::text FROM content_definition
        WHERE pack_id = ? ORDER BY kind, key
        """)
            .param(pack.id())
            .query(
                (rs, index) ->
                    ContentPack.definition(
                        pack.key(), rs.getString("hash"), PackJson.parse(rs.getString("body"))))
            .list();
    var dependencies =
        jdbc.sql(
                """
        SELECT p.hash FROM content_pack p
        JOIN content_pack_dependency d ON p.id = d.dependency_id WHERE d.pack_id = ?
        ORDER BY p.pack_key
        """)
            .param(pack.id())
            .query(String.class)
            .list();
    return new ContentPack(
        pack.key(),
        pack.version(),
        hash,
        pack.ruleset(),
        pack.license(),
        pack.manifest(),
        pack.notice(),
        definitions,
        dependencies,
        List.of());
  }

  private record PackRow(
      UUID id,
      String key,
      String version,
      String ruleset,
      String license,
      String manifest,
      String notice) {}
}
