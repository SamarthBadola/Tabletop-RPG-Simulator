package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.asset.persistence.AssetStore.Asset;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class CharacterPortraits {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final AssetStore store;
  private final ImageUploads uploads;

  CharacterPortraits(
      Campaigns campaigns, CampaignCommands commands, AssetStore store, ImageUploads uploads) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.store = store;
    this.uploads = uploads;
  }

  public void upload(UUID campaign, UUID actor, UUID character, Envelope envelope, byte[] upload) {
    if (!requireVisible(campaign, actor, character)) throw new CampaignException(Code.FORBIDDEN);
    commands.runForMember(
        campaign,
        actor,
        envelope,
        Kind.PORTRAIT_SET,
        Map.of("characterId", character, "sha256", requestHash(upload)),
        clock -> {
          Asset asset = attach(campaign, actor, character, upload);
          return Change.at(
              clock, null, Audience.DM, Map.of(), Map.of("assetId", asset.contentHash()));
        });
  }

  public void remove(UUID campaign, UUID actor, UUID character, Envelope envelope) {
    requireVisible(campaign, actor, character);
    commands.runForMember(
        campaign,
        actor,
        envelope,
        Kind.PORTRAIT_REMOVE,
        Map.of("characterId", character),
        clock -> {
          store.setPortrait(campaign, character, null);
          return Change.at(clock, null, Audience.DM, Map.of(), Map.of("characterId", character));
        });
  }

  public View view(UUID campaign, UUID actor, UUID character) {
    boolean owner = requireVisible(campaign, actor, character);
    var asset =
        store
            .portrait(campaign, character)
            .map(image -> new Image(image.contentHash(), image.width(), image.height()))
            .orElse(null);
    return new View(asset, owner, asset != null);
  }

  public static String requestHash(byte[] upload) {
    return ImageUploads.hash(upload);
  }

  /**
   * Used within the character creation command transaction, after the new character is inserted.
   */
  public void attachNew(UUID campaign, UUID actor, UUID character, byte[] upload) {
    attach(campaign, actor, character, upload);
  }

  private Asset attach(UUID campaign, UUID actor, UUID character, byte[] upload) {
    var asset = uploads.save(campaign, actor, "PORTRAIT", upload);
    store.setPortrait(campaign, character, asset.contentHash());
    return asset;
  }

  private boolean requireVisible(UUID campaign, UUID actor, UUID character) {
    boolean dm = campaigns.requireMember(campaign, actor).role() == Role.DM;
    boolean owner =
        store
            .characterOwner(campaign, character)
            .orElseThrow(() -> new CampaignException(Code.NOT_FOUND))
            .equals(actor);
    if (!owner && !dm) throw new CampaignException(Code.FORBIDDEN);
    return owner;
  }

  public record View(Image image, boolean canUpload, boolean canRemove) {}

  public record Image(String assetId, int widthPx, int heightPx) {}
}
