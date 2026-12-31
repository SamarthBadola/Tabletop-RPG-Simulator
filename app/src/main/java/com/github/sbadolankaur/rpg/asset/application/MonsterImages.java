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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Monster stat block images (FR-AST-001, FR-AST-003): one image serves every copy of a monster. */
@Service
public class MonsterImages {
  private final CampaignCommands commands;
  private final Campaigns campaigns;
  private final AssetStore store;
  private final ImageUploads uploads;
  private final MonsterImageVisibility playerViews;
  private final boolean livePlayerView;

  MonsterImages(
      CampaignCommands commands,
      Campaigns campaigns,
      AssetStore store,
      ImageUploads uploads,
      MonsterImageVisibility playerViews,
      @Value("${features.player-live-view:false}") boolean livePlayerView) {
    this.commands = commands;
    this.campaigns = campaigns;
    this.store = store;
    this.uploads = uploads;
    this.playerViews = playerViews;
    this.livePlayerView = livePlayerView;
  }

  public Reply upload(UUID campaign, UUID dm, Envelope envelope, String monsterKey, byte[] upload) {
    campaigns.requireDm(campaign, dm);
    requireMonster(campaign, dm, monsterKey);
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.MONSTER_IMAGE_SET,
        Map.of("monsterKey", monsterKey, "sha256", ImageUploads.hash(upload)),
        clock -> {
          var image = uploads.save(campaign, dm, "MONSTER", upload);
          String hash = image.contentHash();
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

  /** The bytes of an asset visible to this campaign member (API-AST-003). */
  public Optional<Served> serve(UUID campaign, UUID user, String assetId) {
    boolean dm = campaigns.requireMember(campaign, user).role() == CampaignView.Role.DM;
    if (!assetId.matches("[0-9a-f]{64}")) return Optional.empty();
    return store
        .find(campaign, assetId)
        .filter(asset -> !"AUDIO".equals(asset.kind()))
        .filter(
            asset ->
                (dm
                        && (!"PORTRAIT".equals(asset.kind())
                            || store.isMonsterImage(campaign, assetId)))
                    || store.visiblePortrait(campaign, user, dm, assetId)
                    || store.visibleSharedImage(campaign, user, assetId)
                    || (livePlayerView
                        && "MONSTER".equals(asset.kind())
                        && playerViews.canSeeMonsterImage(campaign, user, assetId)))
        .map(asset -> new Served(asset.mediaType(), store.read(assetId)));
  }

  public record Served(String mediaType, byte[] bytes) {}

  private void requireMonster(UUID campaign, UUID dm, String monsterKey) {
    if (campaigns.contentFor(campaign, dm).find("monster", monsterKey).isEmpty())
      throw new CampaignException(Code.NOT_FOUND);
  }
}
