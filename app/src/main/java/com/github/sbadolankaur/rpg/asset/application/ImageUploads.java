package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.asset.persistence.AssetStore.Asset;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class ImageUploads {
  private final AssetStore store;
  private final UploadLimiter limiter;

  ImageUploads(AssetStore store, UploadLimiter limiter) {
    this.store = store;
    this.limiter = limiter;
  }

  Asset save(UUID campaign, UUID actor, String kind, byte[] upload) {
    limiter.take(actor);
    ImageInspector.Image image;
    try {
      image =
          ImageInspector.inspect(upload, ImageInspector.MONSTER_BYTES, ImageInspector.MONSTER_SIDE);
    } catch (ImageInspector.Refused refused) {
      throw new CampaignException(Code.ASSET_INVALID);
    }
    var bytes = image.bytes();
    if (bytes.length > ImageInspector.MONSTER_BYTES)
      throw new CampaignException(Code.ASSET_INVALID);
    var asset =
        new Asset(
            hash(bytes), kind, image.mediaType(), bytes.length, image.width(), image.height());
    store.save(campaign, asset, bytes);
    return asset;
  }

  static String hash(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
