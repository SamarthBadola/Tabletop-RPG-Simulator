package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.asset.persistence.AssetStore.Asset;
import com.github.sbadolankaur.rpg.asset.persistence.SoundStore;
import com.github.sbadolankaur.rpg.asset.persistence.SoundStore.Track;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Service
public class SoundLibrary {
  private static final int TRACK_LIMIT = 300;
  private static final Set<String> EFFECTS = Set.of("hit", "heal", "miss");
  private final Campaigns campaigns;
  private final com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience;
  private final CampaignCommands commands;
  private final AssetStore assets;
  private final SoundStore sounds;
  private final UploadLimiter limiter;

  SoundLibrary(
      Campaigns campaigns,
      com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience,
      CampaignCommands commands,
      AssetStore assets,
      SoundStore sounds,
      UploadLimiter limiter) {
    this.campaigns = campaigns;
    this.ambience = ambience;
    this.commands = commands;
    this.assets = assets;
    this.sounds = sounds;
    this.limiter = limiter;
  }

  public int maxBytes() {
    return SoundFormat.MAX_BYTES;
  }

  public List<Track> list(UUID campaign, UUID dm) {
    campaigns.requireDm(campaign, dm);
    return sounds.list(campaign);
  }

  public void upload(
      UUID campaign,
      UUID dm,
      Envelope envelope,
      String name,
      String kind,
      String playsOn,
      byte[] bytes) {
    campaigns.requireDm(campaign, dm);
    if (name == null || name.isBlank() || name.strip().length() > 80)
      throw new CampaignException(new FieldError("name", "INCORRECT"));
    if (!"music".equals(kind) && !"effect".equals(kind))
      throw new CampaignException(new FieldError("kind", "INCORRECT"));
    String effect = playsOn == null || playsOn.isBlank() ? null : playsOn;
    if ("effect".equals(kind) ? effect == null || !EFFECTS.contains(effect) : effect != null)
      throw new CampaignException(new FieldError("playsOn", "INCORRECT"));
    String hash = ImageUploads.hash(bytes);
    String label = name.strip();
    commands.run(
        campaign,
        dm,
        envelope,
        Kind.SOUND_UPLOAD,
        new Upload(label, kind, effect, hash),
        clock -> {
          limiter.take(dm);
          var format = SoundFormat.inspect(bytes);
          var replaced =
              effect == null ? java.util.Optional.<UUID>empty() : sounds.effectId(campaign, effect);
          if (replaced.isEmpty() && sounds.count(campaign) >= TRACK_LIMIT)
            throw CampaignException.ruleRefusal(new FieldError("file", "OUT_OF_RANGE"));
          UUID id = replaced.orElseGet(commands::newActionId);
          assets.save(campaign, new Asset(hash, "AUDIO", format.type(), bytes.length, 0, 0), bytes);
          sounds.save(campaign, id, label, kind, effect, format.durationMillis(), hash);
          var result = Map.of("soundId", id);
          return Change.at(clock, "SoundUploaded", Audience.DM, result, result);
        });
  }

  public void remove(UUID campaign, UUID dm, Envelope envelope, UUID id) {
    commands.run(
        campaign,
        dm,
        envelope,
        Kind.SOUND_REMOVE,
        id,
        clock -> {
          ambience.remove(campaign, id);
          if (!sounds.remove(campaign, id)) throw new CampaignException(Code.NOT_FOUND);
          var result = Map.of("soundId", id);
          return Change.at(clock, "SoundRemoved", Audience.DM, result, result);
        });
  }

  public List<SoundStore.EffectCue> recentEffects(UUID campaign, UUID dm) {
    campaigns.requireDm(campaign, dm);
    return sounds.recentEffects(campaign);
  }

  public Audio audio(UUID campaign, UUID dm, UUID id) {
    campaigns.requireDm(campaign, dm);
    var track = sounds.track(campaign, id).orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
    return new Audio(track.hash(), track.mediaType(), assets.resource(track.hash()));
  }

  private record Upload(String name, String kind, String playsOn, String hash) {}

  public record Audio(String hash, String mediaType, Resource resource) {}
}
