package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.asset.persistence.AssetStore.Asset;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Monster stat block images (FR-AST-001, FR-AST-003): one image serves every copy of a monster. */
@Service
public class MonsterImages {
  private final CampaignCommands commands;
  private final Campaigns campaigns;
  private final AssetStore store;
  private final UploadLimiter limiter;

  MonsterImages(
      CampaignCommands commands, Campaigns campaigns, AssetStore store, UploadLimiter limiter) {
    this.commands = commands;
    this.campaigns = campaigns;
    this.store = store;
    this.limiter = limiter;
  }

  public Reply upload(UUID campaign, UUID dm, Envelope envelope, String monsterKey, byte[] upload) {
    campaigns.requireDm(campaign, dm);
    requireMonster(campaign, dm, monsterKey);
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.MONSTER_IMAGE_SET,
        Map.of("monsterKey", monsterKey, "sha256", sha256(upload)),
        clock -> {
          limiter.take(dm);
          ImageInspector.Image image;
          try {
            image =
                ImageInspector.inspect(
                    upload, ImageInspector.MONSTER_BYTES, ImageInspector.MONSTER_SIDE);
          } catch (ImageInspector.Refused refused) {
            throw new CampaignException(Code.ASSET_INVALID);
          }
          String hash = sha256(image.bytes());
          store.save(
              campaign,
              new Asset(
                  hash,
                  "MONSTER",
                  image.mediaType(),
                  image.bytes().length,
                  image.width(),
                  image.height()),
              image.bytes());
          store.map(campaign, monsterKey, hash);
          var data =
              Map.of(
                  "monsterKey",
                  monsterKey,
                  "assetId",
                  hash,
                  "widthPx",
                  image.width(),
                  "heightPx",
                  image.height());
          return new Change(clock.gameSeconds(), "MonsterImageSet", Audience.DM, data, data);
        });
  }

  public Reply remove(UUID campaign, UUID dm, Envelope envelope, String monsterKey) {
    campaigns.requireDm(campaign, dm);
    requireMonster(campaign, dm, monsterKey);
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.MONSTER_IMAGE_REMOVE,
        Map.of("monsterKey", monsterKey),
        clock -> {
          store.unmap(campaign, monsterKey);
          var data = Map.of("monsterKey", monsterKey);
          return new Change(clock.gameSeconds(), "MonsterImageRemoved", Audience.DM, data, data);
        });
  }

  public Optional<Asset> imageOf(UUID campaign, UUID dm, String monsterKey) {
    campaigns.requireDm(campaign, dm);
    return store.mapped(campaign, monsterKey).flatMap(hash -> store.find(campaign, hash));
  }

  /** The bytes of an asset, only for a DM of the campaign that owns it (API-AST-003). */
  public Optional<Served> serve(UUID campaign, UUID user, String assetId) {
    if (campaigns.requireMember(campaign, user).role() != CampaignView.Role.DM)
      return Optional.empty();
    if (!assetId.matches("[0-9a-f]{64}")) return Optional.empty();
    return store
        .find(campaign, assetId)
        .map(asset -> new Served(asset.mediaType(), store.read(assetId)));
  }

  public record Served(String mediaType, byte[] bytes) {}

  private void requireMonster(UUID campaign, UUID dm, String monsterKey) {
    if (campaigns.contentFor(campaign, dm).find("monster", monsterKey).isEmpty())
      throw new CampaignException(Code.NOT_FOUND);
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (java.security.NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
