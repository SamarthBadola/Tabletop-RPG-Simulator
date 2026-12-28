package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.content.ContentInvalid;
import com.github.sbadolankaur.rpg.content.ContentPacks;
import com.github.sbadolankaur.rpg.content.PackLifecycle;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CampaignPackUpgrades {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final ContentPacks packs;
  private final PackLifecycle lifecycle;
  private final ImportLimiter imports;

  CampaignPackUpgrades(
      Campaigns campaigns,
      CampaignCommands commands,
      ContentPacks packs,
      PackLifecycle lifecycle,
      ImportLimiter imports) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.packs = packs;
    this.lifecycle = lifecycle;
    this.imports = imports;
  }

  public List<ContentPacks.SrdVersion> list(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return packs.bundledVersions(campaign);
  }

  @Transactional(readOnly = true)
  public ContentPacks.PackDetail detail(UUID campaign, UUID actor, UUID pack) {
    campaigns.requireDm(campaign, actor);
    return packs.bundledDetail(pack).orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  public String currentVersion() {
    return packs.currentBundledVersion();
  }

  @Transactional(readOnly = true)
  public ContentPacks.UpgradeReview review(
      UUID campaign, UUID actor, UUID pack, String targetVersion) {
    campaigns.requireDm(campaign, actor);
    return packs
        .reviewUpgrade(campaign, pack, targetVersion)
        .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  public Reply apply(
      UUID campaign,
      UUID actor,
      UUID pack,
      Envelope envelope,
      String targetVersion,
      String reviewHash,
      Set<String> groups) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.PACK_UPGRADE,
        new Input(pack, targetVersion, reviewHash, groups.stream().sorted().toList()),
        clock -> {
          var review =
              packs
                  .reviewUpgrade(campaign, pack, targetVersion)
                  .orElseThrow(() -> new CampaignException(Code.PACK_REVIEW_STALE));
          if (!review.hash().equals(reviewHash) || !review.groups().keySet().equals(groups)) {
            throw new CampaignException(Code.PACK_REVIEW_STALE);
          }
          if (!review.blockers().isEmpty()) throw new CampaignException(Code.CONTENT_INVALID);
          if (!packs.applyReviewedUpgrade(campaign, actor, review))
            throw new CampaignException(Code.PACK_REVIEW_STALE);
          return Change.at(
              clock,
              "ContentPackUpgraded",
              Audience.DM,
              Map.of(
                  "previousHash",
                  review.previousHash(),
                  "nextHash",
                  review.nextHash(),
                  "version",
                  targetVersion,
                  "groups",
                  review.groups()),
              Map.of("packId", review.target(), "version", targetVersion));
        });
  }

  public List<PackLifecycle.Version> available(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return lifecycle.list(campaign);
  }

  public int maximumUpload() {
    return lifecycle.maximumBytes();
  }

  public UUID upload(UUID campaign, UUID actor, java.nio.file.Path zip) {
    campaigns.requireDm(campaign, actor);
    return imports.importFile(
        actor,
        () -> {
          try {
            return lifecycle.install(actor, zip);
          } catch (ContentInvalid invalid) {
            throw new CampaignException(
                Code.CONTENT_INVALID,
                Map.of("findings", invalid.findings().stream().limit(100).toList()));
          }
        });
  }

  public void recordUpload(
      UUID campaign, UUID actor, String hash, String outcome, Map<String, ?> report) {
    lifecycle.recordUpload(campaign, actor, hash, outcome, report);
  }

  @Transactional(readOnly = true)
  public PackLifecycle.Review reviewLifecycle(
      UUID campaign, UUID actor, UUID pack, PackLifecycle.Action action) {
    campaigns.requireDm(campaign, actor);
    return lifecycle
        .review(campaign, pack, action)
        .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  public Reply applyLifecycle(
      UUID campaign,
      UUID actor,
      UUID pack,
      Envelope envelope,
      PackLifecycle.Action action,
      String hash,
      Set<String> groups,
      String confirmName) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.PACK_LIFECYCLE,
        new LifecycleInput(pack, action, hash, groups.stream().sorted().toList(), confirmName),
        clock -> {
          var review =
              lifecycle
                  .review(campaign, pack, action)
                  .orElseThrow(() -> new CampaignException(Code.PACK_REVIEW_STALE));
          if (!review.hash().equals(hash) || !review.groups().keySet().equals(groups))
            throw new CampaignException(Code.PACK_REVIEW_STALE);
          if (action == PackLifecycle.Action.DELETE && !review.pack().name().equals(confirmName))
            throw new CampaignException(
                new CampaignException.FieldError(
                    "confirmName",
                    confirmName == null || confirmName.isBlank() ? "REQUIRED" : "INCORRECT"));
          if (!review.blockers().isEmpty())
            throw new CampaignException(
                Code.CONTENT_INVALID, Map.of("blockers", review.blockers()));
          if (!lifecycle.apply(campaign, actor, review))
            throw new CampaignException(Code.PACK_REVIEW_STALE);
          var data = Map.of("packId", pack, "action", action.name(), "groups", review.groups());
          return Change.at(clock, "ContentPackChanged", Audience.DM, data, data);
        });
  }

  private record LifecycleInput(
      UUID pack,
      PackLifecycle.Action action,
      String hash,
      List<String> groups,
      String confirmName) {}

  private record Input(UUID source, String targetVersion, String reviewHash, List<String> groups) {}
}
