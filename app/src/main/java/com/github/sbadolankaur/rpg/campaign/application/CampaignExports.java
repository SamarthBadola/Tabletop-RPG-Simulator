package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore;
import com.github.sbadolankaur.rpg.campaign.persistence.CommandStore;
import com.github.sbadolankaur.rpg.platform.InstanceMac;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CampaignExports {
  private static final long MAX_BYTES = 256L * 1024 * 1024;
  private static final int MAX_ENTRIES = 5000;
  private static final Pattern UUID_TEXT =
      Pattern.compile("(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
  private static final Pattern PACK_HASH = Pattern.compile("sha256:[a-f0-9]{64}");

  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CommandStore clocks;
  private final CheckpointStore checkpoints;
  private final ArchiveAssets assets;
  private final JdbcClient jdbc;
  private final JsonMapper json;
  private final InstanceMac mac;

  CampaignExports(
      Campaigns campaigns,
      CampaignCommands commands,
      CommandStore clocks,
      CheckpointStore checkpoints,
      ArchiveAssets assets,
      JdbcClient jdbc,
      JsonMapper json,
      InstanceMac mac) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.clocks = clocks;
    this.checkpoints = checkpoints;
    this.assets = assets;
    this.jdbc = jdbc;
    this.json = json;
    this.mac = mac;
  }

  @Transactional
  public Download create(UUID campaign, UUID actor) {
    var view = campaigns.requireDm(campaign, actor);
    var clock = clocks.clock(campaign, true);
    String snapshot = checkpoints.capture(campaign, clock.gameSeconds());
    var state = json.readTree(replaceAccounts(snapshot));
    var packs = packs(campaign, state);
    var access = new Access(members(campaign), invites(campaign));
    var hashes = new ArrayList<String>();
    state
        .path("tables")
        .path("asset")
        .forEach(asset -> hashes.add(asset.path("content_hash").asString()));
    var manifest =
        new Manifest(
            1,
            state.path("schemaVersion").asInt(),
            java.util.Objects.toString(
                CampaignExports.class.getPackage().getImplementationVersion(), "dev"),
            "srd-5.1",
            packs);
    if (2L + hashes.size() + packs.stream().filter(Pack::hasArchive).count() > MAX_ENTRIES)
      throw tooLarge();
    Path path = null;
    try {
      path = Files.createTempFile("rpg-campaign-", ".zip");
      try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
        var writer = new ArchiveWriter(zip);
        writer.add("manifest.json", json.writeValueAsBytes(manifest));
        writer.add(
            "state.json", json.writeValueAsBytes(new SavedCampaign(view.name(), access, state)));
        for (Pack pack : packs) {
          if (!pack.hasArchive()) continue;
          var data =
              jdbc.sql(
                      """
              SELECT a.bytes FROM content_pack_archive a JOIN content_pack p ON p.id = a.pack_id
              WHERE p.hash = ?
              """)
                  .param(pack.hash())
                  .query(byte[].class)
                  .single();
          writer.add("packs/" + pack.hash().substring("sha256:".length()) + ".zip", data);
        }
        for (String hash : hashes) writer.add("assets/" + hash, assets.read(hash));
      }
      if (Files.size(path) > MAX_BYTES) throw tooLarge();
      audit(campaign, actor, clock.gameSeconds());
      var slug =
          view.name()
              .toLowerCase(Locale.ROOT)
              .replaceAll("[^a-z0-9]+", "-")
              .replaceAll("^-|-$", "");
      if (slug.isEmpty()) slug = "campaign";
      return new Download(
          path, slug + "-" + LocalDate.now(ZoneOffset.UTC) + ".zip", Files.size(path));
    } catch (IOException failure) {
      remove(path);
      throw new UncheckedIOException(failure);
    } catch (RuntimeException failure) {
      remove(path);
      throw failure;
    }
  }

  private List<Pack> packs(UUID campaign, JsonNode snapshot) {
    var pinned = new java.util.TreeSet<String>();
    for (var reaction : snapshot.path("tables").path("pending_reaction")) {
      for (var hash : reaction.path("continuation").path("packHashes")) {
        if (hash.isString() && PACK_HASH.matcher(hash.asString()).matches())
          pinned.add(hash.asString());
      }
    }
    return jdbc.sql(
            """
        SELECT p.pack_key, p.version, p.hash, cp.position, a.pack_id IS NOT NULL AS has_archive
        FROM content_pack p
        LEFT JOIN campaign_pack cp ON cp.pack_id = p.id AND cp.campaign_id = :campaign
        LEFT JOIN content_pack_archive a ON a.pack_id = p.id
        WHERE cp.pack_id IS NOT NULL OR p.hash = ANY(CAST(string_to_array(:hashes, ',') AS text[]))
        ORDER BY cp.position NULLS LAST, p.pack_key, p.version
        """)
        .param("campaign", campaign)
        .param("hashes", String.join(",", pinned))
        .query(
            (row, index) ->
                new Pack(
                    row.getString("pack_key"),
                    row.getString("version"),
                    row.getString("hash"),
                    row.getObject("position", Long.class),
                    row.getBoolean("has_archive")))
        .list();
  }

  private String replaceAccounts(String snapshot) {
    var users =
        jdbc
            .sql("SELECT id, username FROM app_user")
            .query((row, index) -> Map.entry(row.getString("id"), row.getString("username")))
            .list()
            .stream()
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    return UUID_TEXT
        .matcher(snapshot)
        .replaceAll(
            found -> {
              String original = found.group();
              String username = users.get(original.toLowerCase(Locale.ROOT));
              return Matcher.quoteReplacement(username == null ? original : "account:" + username);
            });
  }

  private List<Member> members(UUID campaign) {
    return jdbc.sql(
            """
        SELECT u.username, m.role FROM campaign_member m JOIN app_user u ON u.id = m.user_id
        WHERE m.campaign_id = ? ORDER BY u.username
        """)
        .param(campaign)
        .query((row, index) -> new Member(row.getString("username"), row.getString("role")))
        .list();
  }

  private List<Invite> invites(UUID campaign) {
    return jdbc.sql(
            """
        SELECT id, expires_at, uses_left, COALESCE(imported_state, CASE
          WHEN revoked_at IS NOT NULL THEN 'REVOKED' WHEN expires_at <= CURRENT_TIMESTAMP THEN 'EXPIRED'
          WHEN uses_left = 0 THEN 'EXHAUSTED' ELSE 'ACTIVE' END) AS state
        FROM invite WHERE campaign_id = ? ORDER BY created_at, id
        """)
        .param(campaign)
        .query(
            (row, index) ->
                new Invite(
                    row.getObject("id", UUID.class),
                    row.getObject("expires_at", OffsetDateTime.class).toString(),
                    row.getInt("uses_left"),
                    row.getString("state")))
        .list();
  }

  private void audit(UUID campaign, UUID actor, long seconds) {
    UUID id = commands.newActionId();
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    clocks.saveAction(
        campaign,
        id,
        actor,
        mac.sign("campaign-export", id.toString()),
        "CAMPAIGN_EXPORT",
        "{}",
        "{}",
        now);
    clocks.addEvent(
        campaign,
        clocks.nextEventSequence(campaign),
        id,
        "CampaignExported",
        seconds,
        "DM",
        "{}",
        now);
  }

  private static void remove(Path path) {
    if (path == null) return;
    try {
      Files.deleteIfExists(path);
    } catch (IOException failure) {
      // The operating system will reclaim a left-over temporary file.
    }
  }

  private static CampaignException tooLarge() {
    return new CampaignException(Code.CONTENT_INVALID, Map.of("rule", "size"));
  }

  private static final class ArchiveWriter {
    private final ZipOutputStream zip;
    private long total;

    private ArchiveWriter(ZipOutputStream zip) {
      this.zip = zip;
    }

    private void add(String name, byte[] bytes) throws IOException {
      total += bytes.length;
      if (total > MAX_BYTES) throw tooLarge();
      zip.putNextEntry(new ZipEntry(name));
      zip.write(bytes);
      zip.closeEntry();
    }
  }

  public record Download(Path path, String filename, long size) implements AutoCloseable {
    @Override
    public void close() {
      remove(path);
    }
  }

  public record Manifest(
      int formatVersion, int schemaVersion, String appVersion, String ruleset, List<Pack> packs) {}

  public record Pack(String key, String version, String hash, Long position, boolean hasArchive) {}

  public record Member(String username, String role) {}

  public record Invite(UUID id, String expiresAt, int usesLeft, String state) {}

  public record Access(List<Member> members, List<Invite> invites) {}

  public record SavedCampaign(String name, Access access, JsonNode state) {}
}
