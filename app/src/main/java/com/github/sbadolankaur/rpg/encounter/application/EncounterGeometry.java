package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;

enum EncounterGeometry {
  UNMAPPED,
  MAPPED;

  void requireManualMovement() {
    if (this == MAPPED) throw new CampaignException(Code.MANUAL_MOVE_NOT_ALLOWED);
  }

  void validateSpellOverrides(boolean distanceSupplied, boolean coverSupplied) {
    if (this == MAPPED) {
      if (distanceSupplied)
        throw new CampaignException(new FieldError("targetDistanceFeet", "INCORRECT"));
      if (coverSupplied) throw new CampaignException(new FieldError("targetCover", "INCORRECT"));
    }
  }

  void validateEnemyNearTarget(Boolean supplied, boolean hasSneakAttack) {
    if (supplied != null && (this == MAPPED || !hasSneakAttack))
      throw new CampaignException(new FieldError("enemyNearTarget", "INCORRECT"));
  }

  /** On a map the grid decides who is next to the target, so the DM supplies no answer. */
  void validateAllyNearTarget(Boolean supplied) {
    if (supplied != null && this == MAPPED)
      throw new CampaignException(new FieldError("allyNearTarget", "INCORRECT"));
  }
}
