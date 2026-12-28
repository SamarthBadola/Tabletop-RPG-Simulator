package com.github.sbadolankaur.rpg.campaign.application;

import java.util.UUID;

public interface ArchiveAssets {
  byte[] read(String hash);

  Installed install(UUID campaign, Entry entry, byte[] bytes);

  record Entry(String hash, String kind, String mediaType, int width, int height) {}

  record Installed(String hash, long sizeBytes) {}
}
