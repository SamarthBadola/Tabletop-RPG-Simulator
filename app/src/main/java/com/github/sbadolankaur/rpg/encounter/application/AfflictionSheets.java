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
  public List<Line> forCharacter(
      UUID campaign, UUID character, ContentSet content, long seconds, boolean dm) {
    return project(content, seconds, store.forCharacter(campaign, character).values(), dm);
  }

  static List<Line> project(
      ContentSet content, long seconds, java.util.Collection<Affliction> instances) {
    return project(content, seconds, instances, true);
  }

  private static List<Line> project(
      ContentSet content, long seconds, java.util.Collection<Affliction> instances, boolean dm) {
    return instances.stream()
        .filter(Affliction::live)
        .filter(instance -> dm || instance.timing().applied())
        .filter(instance -> instance.endsAt() == null || instance.endsAt() > seconds)
        .sorted(Comparator.comparingLong(Affliction::startedAt).thenComparing(Affliction::id))
        .map(instance -> line(content, seconds, instance, dm))
        .filter(Objects::nonNull)
        .toList();
  }

  private static Line line(ContentSet content, long seconds, Affliction instance, boolean dm) {
    return content
        .find("affliction", instance.definitionKey())
        .or(() -> content.find("poison", instance.definitionKey()))
        .or(
            () ->
                instance.kind() == Affliction.Kind.POISON
                    ? content.find("hazard", instance.definitionKey())
                    : java.util.Optional.empty())
        .map(
            definition ->
                new Line(
                    instance.id(),
                    definition.name(),
                    String.valueOf(definition.fields().getOrDefault("text", "")),
                    flags(definition, dm).stream()
                        .filter(flag -> !flag.equals(definition.fields().get("text")))
                        .toList(),
                    instance.timeLeft(seconds),
                    instance.state() == Affliction.State.SUPPRESSED,
                    instance.details().chosenCondition(),
                    (String) definition.fields().get("dmToggle"),
                    instance.details().toggleOn(),
                    instance.details().note(),
                    dm && !instance.timing().applied() ? instance.timing().activationAt() : null,
                    dm ? instance.timing().currentDc() : null,
                    dm && instance.kind().name().startsWith("MADNESS_"),
                    dm
                        && instance.timing().applied()
                        && instance.state() == Affliction.State.ACTIVE
                        && instance.timing().currentDc() != null
                        && CombatPoisons.startOfTurnRepeat(definition)))
        .orElse(null);
  }

  private static List<String> flags(
      com.github.sbadolankaur.rpg.engine.content.Definition definition, boolean dm) {
    if (dm
        && definition.kind().equals("poison")
        && definition.fields().get("notes") instanceof List<?> notes)
      return notes.stream().map(String.class::cast).toList();
    return AfflictionDefinitions.flags(definition);
  }
}
