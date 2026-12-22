package com.github.sbadolankaur.rpg.asset.application;

import java.util.UUID;

public interface MonsterImageVisibility {
  boolean canSeeMonsterImage(UUID campaign, UUID viewer, String image);
}
