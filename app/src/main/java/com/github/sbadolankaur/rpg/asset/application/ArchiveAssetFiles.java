package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.asset.persistence.AssetStore.Asset;
import com.github.sbadolankaur.rpg.campaign.application.ArchiveAssets;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class ArchiveAssetFiles implements ArchiveAssets {
  private final AssetStore assets;

  ArchiveAssetFiles(AssetStore assets) {
    this.assets = assets;
  }

  @Override
  public byte[] read(String hash) {
    return assets.read(hash);
  }

  @Override
  public Installed install(UUID campaign, Entry entry, byte[] bytes) {
    if (!entry.hash().equals(ImageUploads.hash(bytes))) throw invalid();
    try {
      if ("AUDIO".equals(entry.kind())) {
        var sound = SoundFormat.inspect(bytes);
        if (!sound.type().equals(entry.mediaType()) || entry.width() != 0 || entry.height() != 0)
          throw invalid();
      } else {
        int limit = "MAP".equals(entry.kind()) ? 20 * 1024 * 1024 : ImageInspector.MONSTER_BYTES;
        int side = "MAP".equals(entry.kind()) ? 8192 : ImageInspector.MONSTER_SIDE;
        var image = ImageInspector.inspect(bytes, limit, side);
        if (image.width() != entry.width()
            || image.height() != entry.height()
            || !image.mediaType().equals(entry.mediaType())
            || image.bytes().length > limit) throw invalid();
        bytes = image.bytes();
      }
    } catch (ImageInspector.Refused invalid) {
      throw invalid();
    } catch (CampaignException invalid) {
      throw invalid();
    }
    String hash = ImageUploads.hash(bytes);
    assets.save(
        campaign,
        new Asset(
            hash, entry.kind(), entry.mediaType(), bytes.length, entry.width(), entry.height()),
        bytes);
    return new Installed(hash, bytes.length);
  }

  private static CampaignException invalid() {
    return new CampaignException(Code.CONTENT_INVALID, Map.of("rule", "schema"));
  }
}
