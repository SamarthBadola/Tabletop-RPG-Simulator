package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import java.util.List;
import java.util.UUID;

public interface SceneHazardVisibility {
  List<Visible> visible(UUID campaign, UUID scene, ContentSet content);

  record Visible(String name, String text, String area) {}
}
