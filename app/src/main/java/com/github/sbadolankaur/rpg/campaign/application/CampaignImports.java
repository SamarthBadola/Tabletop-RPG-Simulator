package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignExports.Access;
import com.github.sbadolankaur.rpg.campaign.application.CampaignExports.Manifest;
import com.github.sbadolankaur.rpg.campaign.application.CampaignExports.SavedCampaign;
import com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore;
import com.github.sbadolankaur.rpg.campaign.persistence.CommandStore;
import com.github.sbadolankaur.rpg.content.PackLifecycle;
import com.github.sbadolankaur.rpg.platform.BoundedZip;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
public class CampaignImports {
  public static final int MAX_BYTES = 256 * 1024 * 1024;
  private static final Pattern UUID_TEXT =
      Pattern.compile("(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
  private static final Pattern CONTENT_HASH = Pattern.compile("sha256:[a-f0-9]{64}");
  private static final JsonMapper STRICT_JSON =
      JsonMapper.builder(
              tools.jackson.core.json.JsonFactory.builder()
                  .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                  .streamReadConstraints(
                      tools.jackson.core.StreamReadConstraints.builder()
                          .maxNestingDepth(64)
                          .build())
                  .build())
          .build();
  private final Campaigns campaigns;
  private final CommandStore clocks;
  private final CheckpointStore checkpoints;
  private final PackLifecycle packs;
  private final ArchiveAssets assets;
  private final JdbcClient jdbc;
  private final JsonMapper json;

  CampaignImports(
      Campaigns campaigns,
      CommandStore clocks,
      CheckpointStore checkpoints,
      PackLifecycle packs,
      ArchiveAssets assets,
      JdbcClient jdbc,
      JsonMapper json) {
    this.campaigns = campaigns;
    this.clocks = clocks;
    this.checkpoints = checkpoints;
    this.packs = packs;
    this.assets = assets;
    this.jdbc = jdbc;
    this.json = json;
  }

  public Review review(byte[] bytes) {
    return review(
        parse(() -> BoundedZip.read(bytes, MAX_BYTES, 5000, 200, this::entryLimit)), bytes.length);
  }

  public Review review(Path path, int compressedBytes) {
    return review(parse(path), compressedBytes);
  }

  private Review review(Archive archive, int compressedBytes) {
    var owners = match(archive.saved().access());
    return new Review(
        archive.saved().name(),
        archive.manifest().formatVersion(),
        compressedBytes,
        archive.manifest().packs(),
        archive.saved().access().members().stream()
            .map(member -> new OwnerMatch(member.username(), owners.containsKey(member.username())))
            .toList());
  }

  @Transactional
  public UUID create(UUID importer, String name, byte[] bytes) {
    return create(
        importer,
        name,
        parse(() -> BoundedZip.read(bytes, MAX_BYTES, 5000, 200, this::entryLimit)));
  }

  @Transactional
  public UUID create(UUID importer, String name, Path path) {
    return create(importer, name, parse(path));
  }

  private UUID create(UUID importer, String name, Archive archive) {
    String title = name == null || name.isBlank() ? archive.saved().name() : name.strip();
    if (title.isBlank() || title.codePointCount(0, title.length()) > 80) throw invalid("schema");
    try {
      return restore(importer, title, archive);
    } catch (com.github.sbadolankaur.rpg.content.ContentInvalid invalid) {
      throw new CampaignException(
          Code.CONTENT_INVALID,
          Map.of("findings", invalid.findings().stream().limit(100).toList()));
    } catch (DataIntegrityViolationException
        | IllegalArgumentException
        | java.time.DateTimeException invalid) {
      throw invalid("schema");
    }
  }

  private UUID restore(UUID importer, String name, Archive archive) {
    Map<String, UUID> accounts = match(archive.saved().access());
    for (var character : archive.saved().state().path("tables").path("player_character")) {
      String held = character.path("held_owner_username").asString(null);
      if (held != null && !accounts.containsKey(held)) {
        var account = findAccount(held);
        account.ifPresent(id -> accounts.put(held, id));
      }
    }
    Map<String, UUID> installed = new HashMap<>();
    for (var pack : archive.manifest().packs()) {
      UUID id =
          jdbc.sql("SELECT id FROM content_pack WHERE hash = ?")
              .param(pack.hash())
              .query(UUID.class)
              .optional()
              .orElse(null);
      if (id == null && pack.hasArchive()) {
        id = packs.install(importer, archive.files().get(packFile(pack.hash())));
        String installedHash =
            jdbc.sql("SELECT hash FROM content_pack WHERE id = ?")
                .param(id)
                .query(String.class)
                .single();
        if (!pack.hash().equals(installedHash)) throw invalid("schema");
      }
      if (id == null)
        throw new CampaignException(
            Code.CONTENT_INVALID,
            Map.of("rule", "schema", "pack", pack.key(), "version", pack.version()));
      installed.put(pack.hash(), id);
    }
    UUID campaign = campaigns.create(importer, name).id();
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    for (UUID player : new HashSet<>(accounts.values())) {
      if (player.equals(importer)) continue;
      jdbc.sql(
              """
          INSERT INTO campaign_member (campaign_id, user_id, role, joined_at)
          VALUES (?, ?, 'PLAYER', ?)
          """)
          .params(campaign, player, now)
          .update();
    }
    var state = (ObjectNode) archive.saved().state().deepCopy();
    var tables = (ObjectNode) state.path("tables");
    var originals = new HashMap<String, UUID>();
    for (var rows : tables.properties())
      for (var row : rows.getValue()) {
        String before = row.path("campaign_id").asString(null);
        if (before != null) originals.put(before, campaign);
      }
    for (var row : tables.path("campaign_pack")) {
      long position = row.path("position").asLong(-1);
      String key = row.path("pack_key").asString();
      var ref =
          archive.manifest().packs().stream()
              .filter(
                  pack ->
                      pack.position() != null
                          && pack.position() == position
                          && pack.key().equals(key))
              .findFirst()
              .orElseThrow(() -> invalid("schema"));
      originals.put(row.path("pack_id").asString(), installed.get(ref.hash()));
    }
    for (var row : tables.path("player_character")) {
      String owner = row.path("owner_id").asString();
      if (!owner.startsWith("account:")) throw invalid("schema");
      String username =
          row.path("held_owner_username").asString(owner.substring("account:".length()));
      ((ObjectNode) row)
          .put("owner_id", "account:" + username)
          .put("held_owner_username", accounts.containsKey(username) ? null : username);
    }
    excludeHeldFromEncounterSetup(tables);
    Map<String, String> assetsChanged = new HashMap<>();
    for (var row : tables.path("asset")) {
      String hash = row.path("content_hash").asString();
      var imported =
          assets.install(
              campaign,
              new ArchiveAssets.Entry(
                  hash,
                  row.path("kind").asString(),
                  row.path("media_type").asString(),
                  row.path("width_px").asInt(),
                  row.path("height_px").asInt()),
              archive.files().get("assets/" + hash));
      assetsChanged.put(hash, imported.hash());
      var writable = (ObjectNode) row;
      writable.put("size_bytes", imported.sizeBytes());
    }
    var rewritten = (ObjectNode) rewrite(state, originals, accounts, importer, assetsChanged);
    remapHistory((ObjectNode) rewritten.path("tables"));
    long seconds = checkpoints.restore(campaign, rewritten.toString());
    var clock = clocks.clock(campaign, true);
    clocks.updateClock(
        campaign, clock.gameSeconds(), seconds, Math.incrementExact(clock.version()));
    for (var invite : archive.saved().access().invites()) {
      OffsetDateTime expires = OffsetDateTime.parse(invite.expiresAt());
      if (invite.usesLeft() < 0 || invite.usesLeft() > 20) throw invalid("schema");
      byte[] unusable = new byte[32];
      new java.security.SecureRandom().nextBytes(unusable);
      jdbc.sql(
              """
          INSERT INTO invite (id, campaign_id, code_hash, created_by, created_at, expires_at,
                              max_uses, uses_left, revoked_at, imported_state)
          VALUES (?, ?, ?, ?, ?, ?, 20, ?, ?, ?)
          """)
          .params(
              fresh(),
              campaign,
              unusable,
              importer,
              expires.minusMinutes(1),
              expires,
              invite.usesLeft(),
              now,
              invite.state())
          .update();
    }
    return campaign;
  }

  private static void excludeHeldFromEncounterSetup(ObjectNode tables) {
    var held = new HashSet<String>();
    for (var character : tables.path("player_character")) {
      if (character.path("held_owner_username").isString())
        held.add(character.path("id").asString());
    }
    if (held.isEmpty()) return;
    var drafts = new HashSet<String>();
    for (var encounter : tables.path("encounter")) {
      if ("SETUP".equals(encounter.path("state").asString()))
        drafts.add(encounter.path("id").asString());
    }
    var excluded = new HashSet<String>();
    var roster = (tools.jackson.databind.node.ArrayNode) tables.path("combatant");
    for (int i = roster.size() - 1; i >= 0; i--) {
      var combatant = roster.get(i);
      if (drafts.contains(combatant.path("encounter_id").asString())
          && held.contains(combatant.path("character_id").asString())) {
        excluded.add(combatant.path("id").asString());
        roster.remove(i);
      }
    }
    if (excluded.isEmpty()) return;
    for (String name : List.of("affliction", "fall_event")) {
      var rows = (tools.jackson.databind.node.ArrayNode) tables.path(name);
      for (int i = rows.size() - 1; i >= 0; i--) {
        if (excluded.contains(rows.get(i).path("combatant_id").asString())) rows.remove(i);
      }
    }
  }

  private JsonNode rewrite(
      JsonNode node,
      Map<String, UUID> ids,
      Map<String, UUID> accounts,
      UUID importer,
      Map<String, String> assetHashes) {
    if (node.isObject()) {
      var result = json.createObjectNode();
      for (var entry : node.properties())
        result.set(
            rewriteText(entry.getKey(), ids, accounts, importer, assetHashes),
            rewrite(entry.getValue(), ids, accounts, importer, assetHashes));
      return result;
    }
    if (node.isArray()) {
      var result = json.createArrayNode();
      for (var element : node) result.add(rewrite(element, ids, accounts, importer, assetHashes));
      return result;
    }
    return node.isString()
        ? json.getNodeFactory()
            .stringNode(rewriteText(node.asString(), ids, accounts, importer, assetHashes))
        : node;
  }

  private static String rewriteText(
      String value,
      Map<String, UUID> ids,
      Map<String, UUID> accounts,
      UUID importer,
      Map<String, String> assetHashes) {
    if (value.startsWith("account:"))
      return accounts.getOrDefault(value.substring("account:".length()), importer).toString();
    String hash = assetHashes.get(value);
    if (hash != null) return hash;
    return UUID_TEXT
        .matcher(value)
        .replaceAll(
            match ->
                Matcher.quoteReplacement(
                    ids.computeIfAbsent(match.group(), ignored -> fresh()).toString()));
  }

  private Map<String, UUID> match(Access access) {
    var matched = new LinkedHashMap<String, UUID>();
    for (var member : access.members())
      findAccount(member.username()).ifPresent(account -> matched.put(member.username(), account));
    return matched;
  }

  private java.util.Optional<UUID> findAccount(String username) {
    return jdbc.sql("SELECT id FROM app_user WHERE username = ?")
        .param(username)
        .query(UUID.class)
        .optional();
  }

  private void remapHistory(ObjectNode tables) {
    var sequences = new TreeSet<Long>();
    for (var table : List.of("campaign_event", "combat_event"))
      tables.path(table).forEach(event -> sequences.add(event.path("log_sequence").asLong()));
    tables
        .path("story_reminder")
        .forEach(reminder -> sequences.add(reminder.path("created_log_sequence").asLong()));
    tables
        .path("journal_candidate_review")
        .forEach(review -> sequences.add(review.path("source_sequence").asLong()));
    var assigned = reserve("campaign_log_sequence", sequences.size()).iterator();
    var remapped = new HashMap<Long, Long>();
    for (long sequence : sequences) remapped.put(sequence, assigned.next());
    for (String table :
        List.of("campaign_event", "combat_event", "story_reminder", "journal_candidate_review")) {
      for (var row : tables.path(table)) {
        String field =
            switch (table) {
              case "story_reminder" -> "created_log_sequence";
              case "journal_candidate_review" -> "source_sequence";
              default -> "log_sequence";
            };
        ((ObjectNode) row).put(field, remapped.get(row.path(field).asLong()));
      }
    }
    regenerateIdentity(tables.path("campaign_event"), "campaign_event_id_seq", "id");
    regenerateIdentity(tables.path("combat_event"), "combat_event_seq_seq", "seq");
    regenerateIdentity(tables.path("journal_entry"), "journal_entry_seq_seq", "seq");
  }

  private List<Long> reserve(String sequence, int count) {
    return jdbc.sql("SELECT nextval(CAST(? AS regclass)) FROM generate_series(1, ?)")
        .params(sequence, count)
        .query(Long.class)
        .list();
  }

  private void regenerateIdentity(JsonNode rows, String sequence, String field) {
    var numbers = reserve(sequence, rows.size()).iterator();
    var ordered = new ArrayList<ObjectNode>();
    for (var row : rows) ordered.add((ObjectNode) row);
    ordered.sort(java.util.Comparator.comparingLong(row -> row.path(field).asLong()));
    for (var row : ordered) row.put(field, numbers.next());
  }

  private Archive parse(Path path) {
    return parse(() -> BoundedZip.read(path, MAX_BYTES, 5000, 200, this::entryLimit));
  }

  private int entryLimit(String filename) {
    if ("manifest.json".equals(filename)) return 1024 * 1024;
    if (filename.startsWith("assets/")) return 25 * 1024 * 1024;
    if (filename.startsWith("packs/")) return packs.maximumBytes();
    return MAX_BYTES;
  }

  private Archive parse(Supplier<Map<String, byte[]>> read) {
    Map<String, byte[]> files;
    try {
      files = read.get();
    } catch (BoundedZip.Invalid invalid) {
      throw invalid(invalid.getMessage());
    }
    try {
      var manifest = STRICT_JSON.readValue(files.get("manifest.json"), Manifest.class);
      var saved = STRICT_JSON.readValue(files.get("state.json"), SavedCampaign.class);
      if (manifest.formatVersion() != 1 || manifest.schemaVersion() != 1)
        throw invalid("format-version");
      if (!"srd-5.1".equals(manifest.ruleset())
          || saved.state().path("schemaVersion").asInt() != 1
          || saved.name().isBlank()
          || saved.name().length() > 80) throw invalid("schema");
      var tables = saved.state().path("tables");
      if (!checkpoints.hasArchiveTables(tables)) throw invalid("schema");
      var known = new HashSet<>(List.of("manifest.json", "state.json"));
      var usernames = new HashSet<String>();
      for (var member : saved.access().members())
        if (!member.username().matches("[A-Za-z0-9_-]{3,32}")
            || !usernames.add(member.username())
            || (!"DM".equals(member.role()) && !"PLAYER".equals(member.role())))
          throw invalid("schema");
      var packSets = new HashSet<String>();
      for (var pack : manifest.packs()) {
        if (!CONTENT_HASH.matcher(pack.hash()).matches() || !packSets.add(pack.hash()))
          throw invalid("schema");
        if (pack.hasArchive()) known.add(packFile(pack.hash()));
      }
      for (var row : tables.path("asset")) {
        String hash = row.path("content_hash").asString();
        if (!hash.matches("[0-9a-f]{64}")) throw invalid("schema");
        known.add("assets/" + hash);
      }
      if (!files.keySet().equals(known)) throw invalid("schema");
      return new Archive(manifest, saved, files);
    } catch (tools.jackson.core.JacksonException
        | NullPointerException
        | IllegalArgumentException invalid) {
      throw invalid("schema");
    }
  }

  private static String packFile(String hash) {
    return "packs/" + hash.substring("sha256:".length()) + ".zip";
  }

  private static CampaignException invalid(String rule) {
    return new CampaignException(Code.CONTENT_INVALID, Map.of("rule", rule));
  }

  private static UUID fresh() {
    return ServerIds.at(Instant.now());
  }

  public record Review(
      String name,
      int formatVersion,
      int compressedBytes,
      List<CampaignExports.Pack> packs,
      List<OwnerMatch> owners) {}

  public record OwnerMatch(String username, boolean matched) {}

  private record Archive(Manifest manifest, SavedCampaign saved, Map<String, byte[]> files) {}
}
