package com.github.sbadolankaur.rpg.character.application;

import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import java.util.List;
import java.util.UUID;

public interface CharacterAfflictions {
  List<Line> forCharacter(
      UUID campaign, UUID character, ContentSet content, long seconds, boolean dm);

  record Line(
      UUID id,
      String name,
      String text,
      List<String> flags,
      Long timeLeft,
      boolean suppressed,
      String chosenCondition,
      String toggleLabel,
      boolean toggleOn,
      String note,
      Long activationAt,
      Integer currentDc,
      boolean offersManualSpellCure,
      boolean offersManualPoisonRepeat) {}
}
