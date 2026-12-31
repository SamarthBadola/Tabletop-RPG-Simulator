package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.journal.application.HandoutView;
import com.github.sbadolankaur.rpg.journal.application.JournalAudience;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class SceneImages implements HandoutView {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final ImageUploads uploads;
  private final AssetStore assets;
  private final EncounterNotifier notifier;

  SceneImages(
      Campaigns campaigns,
      CampaignCommands commands,
      ImageUploads uploads,
      AssetStore assets,
      EncounterNotifier notifier) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.uploads = uploads;
    this.assets = assets;
    this.notifier = notifier;
  }

  public int maxBytes() {
    return ImageInspector.MONSTER_BYTES;
  }

  public CampaignCommands.Reply preview(
      UUID campaign, UUID dm, Envelope envelope, UUID scene, byte[] bytes) {
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.SCENE_IMAGE_SET,
        new SceneUpload(scene, ImageUploads.hash(bytes)),
        clock -> {
          if (!assets.hasScene(campaign, scene)) throw new CampaignException(Code.NOT_FOUND);
          var asset = uploads.save(campaign, dm, "SCENE", bytes);
          assets.setSceneImage(campaign, scene, asset.contentHash());
          var result =
              Map.of(
                  "sceneId",
                  scene,
                  "assetId",
                  asset.contentHash(),
                  "widthPx",
                  asset.width(),
                  "heightPx",
                  asset.height());
          return Change.at(clock, "SceneImageSet", Audience.DM, result, result);
        });
  }

  public CampaignCommands.Reply handout(
      UUID campaign,
      UUID dm,
      Envelope envelope,
      String title,
      JournalAudience audience,
      byte[] bytes) {
    if (title == null || title.isBlank() || title.strip().length() > 120)
      throw new CampaignException(new FieldError("title", "INCORRECT"));
    String label = title.strip();
    return commands.run(
        campaign,
        dm,
        envelope,
        Kind.HANDOUT_UPLOAD,
        new HandoutUpload(label, audience, ImageUploads.hash(bytes)),
        clock -> {
          if (!assets.handoutRecipients(campaign, audience.players()))
            throw new CampaignException(new FieldError("playerIds", "INCORRECT"));
          var asset = uploads.save(campaign, dm, "HANDOUT", bytes);
          UUID handout = commands.newActionId();
          assets.addHandout(campaign, handout, label, asset.contentHash(), audience);
          if (audience.scope() == JournalAudience.Scope.ALL)
            notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, "ALL", null);
          for (UUID viewer : audience.players())
            notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, "PLAYERS", viewer);
          var result =
              Map.of(
                  "handoutId",
                  handout,
                  "assetId",
                  asset.contentHash(),
                  "title",
                  label,
                  "widthPx",
                  asset.width(),
                  "heightPx",
                  asset.height());
          return Change.at(clock, "HandoutUploaded", Audience.DM, result, result);
        });
  }

  @Override
  public List<Handout> handouts(UUID campaign, UUID viewer) {
    boolean dm = campaigns.requireMember(campaign, viewer).role() == Role.DM;
    return assets.visibleHandouts(campaign, viewer, dm);
  }

  private record SceneUpload(UUID scene, String hash) {}

  private record HandoutUpload(String title, JournalAudience audience, String hash) {}
}
