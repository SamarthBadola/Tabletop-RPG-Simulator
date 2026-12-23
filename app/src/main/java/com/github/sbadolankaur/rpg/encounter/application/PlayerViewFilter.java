package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.asset.application.MonsterImageVisibility;
import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.persistence.CampaignStore;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.platform.web.CreatureCards;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** The player table receives only these projections of the encounter state (SEC-012). */
@Service
public class PlayerViewFilter implements MonsterImageVisibility {
  private final Campaigns campaigns;
  private final CampaignStore members;
  private final EncounterCommands commands;
  private final EncounterStore encounters;
  private final AssetStore assets;

  PlayerViewFilter(
      Campaigns campaigns,
      CampaignStore members,
      EncounterCommands commands,
      EncounterStore encounters,
      AssetStore assets) {
    this.campaigns = campaigns;
    this.members = members;
    this.commands = commands;
    this.encounters = encounters;
    this.assets = assets;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Table current(UUID campaign, UUID viewer) {
    var member = campaigns.requireMember(campaign, viewer);
    var running = encounters.running(campaign);
    if (running.isEmpty()) return new Table(null, false, List.of());
    UUID encounter = running.orElseThrow().id();
    if (member.role() == Role.DM) return new Table(encounter, false, List.of());
    return project(campaign, encounter, viewer);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Table encounter(UUID campaign, UUID encounter, UUID viewer) {
    Table current = current(campaign, viewer);
    if (!encounter.equals(current.encounterId())) {
      throw new CampaignException(CampaignException.Code.NOT_FOUND);
    }
    return current;
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public boolean canSeeMonsterImage(UUID campaign, UUID viewer, String image) {
    return current(campaign, viewer).creatures().stream()
        .anyMatch(row -> row.monster() && image.equals(row.portraitAssetId()));
  }

  private Table project(UUID campaign, UUID encounter, UUID viewer) {
    UUID dm =
        members
            .dungeonMaster(campaign)
            .orElseThrow(() -> new CampaignException(CampaignException.Code.NOT_FOUND));
    var context = commands.mapContext(campaign, encounter, dm);
    return project(context, viewer, assets.encounterImages(campaign, encounter));
  }

  static Table project(
      EncounterCommands.Context context, UUID viewer, java.util.Map<UUID, String> images) {
    var ordered =
        context.entries.values().stream()
            .filter(Entry::present)
            .sorted(Encounters.ORDER)
            .map(entry -> context.creature(entry.id()))
            .toList();
    var observers = ordered.stream().filter(creature -> controls(viewer, creature)).toList();
    var rows =
        ordered.stream()
            .flatMap(
                creature -> {
                  boolean own = controls(viewer, creature);
                  var witnesses =
                      observers.stream()
                          .filter(observer -> MappedEncounters.canSee(context, observer, creature))
                          .toList();
                  if (!own && witnesses.isEmpty()) return java.util.stream.Stream.empty();
                  boolean healthVisible =
                      own
                          || !context.automaticSight()
                          || witnesses.stream()
                              .anyMatch(
                                  observer ->
                                      MappedEncounters.clearlySees(
                                          context, observer, creature, false));
                  return java.util.stream.Stream.of(
                      row(creature, images.get(creature.entry().id()), own, healthVisible));
                })
            .toList();
    boolean yourTurn =
        observers.stream()
            .anyMatch(creature -> creature.entry().id().equals(context.table.acting()));
    return new Table(context.table.id(), yourTurn, rows);
  }

  private static boolean controls(UUID viewer, Creature creature) {
    return viewer.equals(creature.owner()) || viewer.equals(creature.entry().state().controller());
  }

  private static Row row(Creature creature, String image, boolean own, boolean healthVisible) {
    boolean monster = creature.entry().monster() != null;
    var health = creature.vitals().health();
    boolean unconscious = creature.conditions().contains(CombatConditions.UNCONSCIOUS);
    var descriptor =
        monster ? MonsterHealthDescriptor.visible(health, unconscious, healthVisible) : null;
    String state =
        descriptor == null
            ? own && !monster
                ? CreatureCards.state(health.current(), health.state() == State.DEAD, unconscious)
                : null
            : descriptor.portraitState;
    var position = creature.entry().position();
    return new Row(
        creature.entry().id(),
        creature.name(),
        image,
        monster,
        descriptor == null ? null : descriptor.label,
        state,
        own && !monster ? health.current() : null,
        own && !monster ? health.maximum() : null,
        position == null ? null : position.column(),
        position == null ? null : position.row());
  }

  public record Table(UUID encounterId, boolean yourTurn, List<Row> creatures) {}

  public record Row(
      UUID id,
      String name,
      String portraitAssetId,
      boolean monster,
      String healthDescriptor,
      String cardState,
      Integer ownHitPoints,
      Integer ownMaximumHitPoints,
      Integer column,
      Integer row) {}
}
