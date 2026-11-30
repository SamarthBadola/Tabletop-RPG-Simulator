package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.character.application.CharacterAfflictions;
import com.github.sbadolankaur.rpg.encounter.persistence.AfflictionStore;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import com.github.sbadolankaur.rpg.engine.affliction.AfflictionDefinitions;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class AfflictionSheets implements CharacterAfflictions {
  private final AfflictionStore store;

  AfflictionSheets(AfflictionStore store) {
    this.store = store;
  }

  @Override
  public List<Line> forCharacter(UUID campaign, UUID character, ContentSet content, long seconds) {
    return store.forCharacter(campaign, character).values().stream()
        .filter(Affliction::live)
        .filter(instance -> instance.endsAt() == null || instance.endsAt() > seconds)
        .sorted(Comparator.comparingLong(Affliction::startedAt).thenComparing(Affliction::id))
        .map(instance -> line(content, seconds, instance))
        .filter(Objects::nonNull)
        .toList();
  }

  private static Line line(ContentSet content, long seconds, Affliction instance) {
    return content
        .find("affliction", instance.definitionKey())
        .or(() -> content.find("poison", instance.definitionKey()))
        .map(
            definition ->
                new Line(
                    definition.name(),
                    String.valueOf(definition.fields().getOrDefault("text", "")),
                    AfflictionDefinitions.flags(definition),
                    instance.timeLeft(seconds),
                    instance.state() == Affliction.State.SUPPRESSED))
        .orElse(null);
  }
}
