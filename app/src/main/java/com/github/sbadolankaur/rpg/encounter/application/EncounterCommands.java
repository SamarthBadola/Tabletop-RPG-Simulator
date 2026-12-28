package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.CampaignTimeEffects;
import com.github.sbadolankaur.rpg.campaign.application.CampaignTimeEffects.Delta;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.persistence.CommandStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore.Window;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.content.ContentPacks;
import com.github.sbadolankaur.rpg.encounter.application.CombatActions.Attack;
import com.github.sbadolankaur.rpg.encounter.application.CombatActions.Check;
import com.github.sbadolankaur.rpg.encounter.application.CombatActions.ManualMove;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Table;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.encounter.persistence.AfflictionStore;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.encounter.persistence.FallStore;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore;
import com.github.sbadolankaur.rpg.encounter.persistence.SpellLightStore;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.combat.Exhaustion;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.dice.RandomSource;
import com.github.sbadolankaur.rpg.engine.dice.RollResult;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice.Point;
import com.github.sbadolankaur.rpg.engine.hazard.HazardInstance;
import com.github.sbadolankaur.rpg.engine.kernel.HitPointRules;
import com.github.sbadolankaur.rpg.engine.kernel.SettingsView;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Prompt;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Event;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Trigger;
import com.github.sbadolankaur.rpg.platform.InstanceMac;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import io.micrometer.core.instrument.MeterRegistry;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class EncounterCommands {
  private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(EncounterCommands.class);
  private final Campaigns campaigns;
  private final CampaignCommands campaignCommands;
  private final PlayerReactions playerReactions;
  private final CampaignSettings settings;
  private final CampaignTimeEffects timeEffects;
  private final CommandStore clocks;
  private final EncounterStore store;
  private final MapTriggers mapTriggers;
  private final com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore checkpoints;
  private final com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience;
  private final CombatRoster roster;
  private final InstanceMac mac;
  private final JsonMapper json;
  private final EncounterDice random;
  private final ReactionStore reactions;
  private final ContentPacks contentPacks;
  private final MeterRegistry metrics;
  private final AfflictionStore afflictions;
  private final HazardStore hazards;
  private final FallStore falls;
  private final BattleMapStore maps;
  private final SpellLightStore spellLight;
  private final boolean mappedHazardsEnabled;
  private final boolean mappedLightingEnabled;

  @org.springframework.beans.factory.annotation.Value("${features.player-live-view:false}")
  private boolean livePlayerView;

  public boolean mappedLightingEnabled() {
    return mappedLightingEnabled;
  }

  private final com.github.sbadolankaur.rpg.campaign.persistence.PlayStore scenes;

  EncounterCommands(
      Campaigns campaigns,
      CampaignCommands campaignCommands,
      PlayerReactions playerReactions,
      CampaignSettings settings,
      CampaignTimeEffects timeEffects,
      CommandStore clocks,
      EncounterStore store,
      MapTriggers mapTriggers,
      com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore checkpoints,
      com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience,
      CombatRoster roster,
      InstanceMac mac,
      JsonMapper json,
      EncounterDice random,
      ReactionStore reactions,
      ContentPacks contentPacks,
      MeterRegistry metrics,
      AfflictionStore afflictions,
      HazardStore hazards,
      FallStore falls,
      BattleMapStore maps,
      SpellLightStore spellLight,
      com.github.sbadolankaur.rpg.campaign.persistence.PlayStore scenes,
      @org.springframework.beans.factory.annotation.Value("${app.mapped-hazards.enabled:false}")
          boolean mappedHazardsEnabled,
      @org.springframework.beans.factory.annotation.Value("${app.mapped-lighting.enabled:false}")
          boolean mappedLightingEnabled) {
    this.campaigns = campaigns;
    this.campaignCommands = campaignCommands;
    this.playerReactions = playerReactions;
    this.settings = settings;
    this.timeEffects = timeEffects;
    this.clocks = clocks;
    this.store = store;
    this.mapTriggers = mapTriggers;
    this.checkpoints = checkpoints;
    this.ambience = ambience;
    this.roster = roster;
    this.mac = mac;
    this.json = json;
    this.random = random;
    this.reactions = reactions;
    this.contentPacks = contentPacks;
    this.metrics = metrics;
    this.afflictions = afflictions;
    this.hazards = hazards;
    this.falls = falls;
    this.maps = maps;
    this.spellLight = spellLight;
    this.mappedHazardsEnabled = mappedHazardsEnabled;
    this.mappedLightingEnabled = mappedLightingEnabled;
    this.scenes = scenes;
  }

  CampaignCommands.Change startSceneSpell(
      UUID campaign,
      UUID scene,
      UUID actor,
      Envelope envelope,
      CampaignCommands.Clock clock,
      List<UUID> participants,
      CombatSpellcasting.Cast cast) {
    if (cast.actor() == null || !participants.contains(cast.actor()))
      throw CombatSpellcasting.invalid("casterId", "INCORRECT");
    if (!participants.containsAll(cast.targetIds()))
      throw CombatSpellcasting.invalid("targetIds", "INCORRECT");
    return startSceneAction(
        campaign, scene, actor, envelope, clock, participants, cast, null, null, null, null, null);
  }

  CampaignCommands.Change startSceneAction(
      UUID campaign,
      UUID scene,
      UUID actor,
      Envelope envelope,
      CampaignCommands.Clock clock,
      List<UUID> participants,
      CombatSpellcasting.Cast cast,
      Encounters.HazardInput hazard,
      CombatAfflictions.Start affliction,
      HazardInteractions.Check hazardCheck,
      CombatAfflictions.Change afflictionChange,
      CombatPoisons.Exposure poison) {
    if (hazard != null && !participants.containsAll(hazard.targetIds()))
      throw CombatSpellcasting.invalid("targetIds", "INCORRECT");
    if (affliction != null && !participants.contains(affliction.targetId()))
      throw CombatSpellcasting.invalid("targetId", "INCORRECT");
    if (hazardCheck != null
        && hazardCheck.observerId() != null
        && !participants.contains(hazardCheck.observerId()))
      throw CombatSpellcasting.invalid("observerId", "INCORRECT");
    if (afflictionChange != null && !participants.contains(afflictionChange.targetId()))
      throw CombatSpellcasting.invalid("targetId", "INCORRECT");
    if (poison != null && !participants.contains(poison.targetId()))
      throw CombatSpellcasting.invalid("targetId", "INCORRECT");
    var content = roster.content(campaign, actor);
    var effective = settings.effective(campaign, actor);
    var saved =
        new SceneAction(
            cast,
            participants,
            json.valueToTree(effective.values()),
            content.packHashes(),
            ReactionReplay.Continuation.empty(),
            0,
            0,
            null,
            hazard,
            affliction,
            hazardCheck,
            afflictionChange,
            poison,
            mappedLightingEnabled ? Boolean.TRUE : null);
    return resolveSceneAction(campaign, scene, actor, envelope, clock, saved, null, null);
  }

  CampaignCommands.Change resumeSceneAction(
      UUID campaign,
      UUID actor,
      Envelope envelope,
      CampaignCommands.Clock clock,
      Window window,
      String option) {
    var saved = json.treeToValue(window.continuation(), SceneAction.class);
    return resolveSceneAction(
        campaign, window.scene(), actor, envelope, clock, saved, window, option);
  }

  private static List<Entry> sceneEntries(List<UUID> participants) {
    var entries = new ArrayList<Entry>();
    for (UUID participant : participants) {
      int position = entries.size() + 1;
      entries.add(
          new Entry(
              participant,
              participant,
              null,
              position,
              -position,
              position,
              EncounterState.Tactics.initial(1, false, List.of()),
              null));
    }
    return entries;
  }

  public List<CampaignCommands.Event> advanceBreath(
      UUID campaign, UUID actor, UUID encounter, long seconds) {
    var table = store.find(campaign, encounter, true).orElseThrow();
    var entries = store.entries(encounter);
    boolean holding =
        entries.stream()
            .anyMatch(
                entry ->
                    entry.present()
                        && entry.breath().state()
                            == com.github.sbadolankaur.rpg.engine.affliction.Breath.State.HOLDING);
    if (!holding) return List.of();
    var context =
        new Context(
            table,
            actor,
            seconds,
            table.version(),
            settings.effective(campaign, actor),
            roster.content(campaign, actor),
            entries);
    CombatEnvironment.advanceBreath(context);
    return context.events.stream().map(EncounterCommands::environmentAudit).toList();
  }

  /** Called by campaign clock commands while holding the campaign lock. */
  public List<CampaignCommands.Event> activateAfflictions(UUID campaign, UUID actor, long end) {
    return activateAfflictions(campaign, actor, end, random);
  }

  public List<CampaignCommands.Event> activateAfflictions(
      UUID campaign, UUID actor, long end, RandomSource draws) {
    var due = afflictions.activatingInCampaign(campaign, end);
    if (due.isEmpty()) return List.of();
    var effective = settings.effective(campaign, actor);
    var content = roster.content(campaign, actor);
    var audit = new ArrayList<CampaignCommands.Event>();
    var detached = new HashMap<UUID, Context>();
    for (var activation : due) {
      var context =
          detached.computeIfAbsent(
              activation.encounter(),
              encounter -> {
                if (encounter == null)
                  return clockScene(campaign, actor, end, effective, content, due);
                var table = store.find(campaign, encounter, true).orElseThrow();
                return new Context(
                    table,
                    actor,
                    end,
                    table.version(),
                    effective,
                    content,
                    store.entries(encounter));
              });
      context.resolutionRandom = draws;
      context.activate(activation.target(), activation.instance());
      for (var event : context.events)
        audit.add(
            new CampaignCommands.Event(
                "SceneEnvironmentEvent",
                event.gameSeconds(),
                CampaignCommands.Audience.valueOf(event.audience()),
                Map.of("eventType", event.type(), "data", event.payload()),
                event.recipient()));
      context.events.clear();
    }
    for (var context : detached.values()) {
      if (!context.scene
          && !context.originals.isEmpty()
          && context.table.phase() != EncounterState.Phase.FINISHED)
        store.update(context.table, Math.incrementExact(context.table.version()));
    }
    return List.copyOf(audit);
  }

  public List<CampaignCommands.Event> diseasesAfterRest(
      UUID campaign, UUID actor, long end, List<UUID> participants, Set<UUID> diseaseSaves) {
    var context =
        campaignContext(
            campaign,
            actor,
            end,
            settings.effective(campaign, actor),
            roster.content(campaign, actor),
            participants);
    for (UUID character : participants) {
      if (context.creature(character).vitals().health().state()
          == com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State.DEAD) continue;
      var instances =
          context.afflictions(character).values().stream()
              .filter(
                  instance ->
                      instance.kind() == Affliction.Kind.DISEASE
                          && instance.state() == Affliction.State.ACTIVE
                          && instance.timing().applied())
              .sorted(java.util.Comparator.comparing(Affliction::id))
              .toList();
      for (var instance : instances) {
        context.rootActionId = instance.id();
        CombatDiseases.afterLongRest(
            context, character, instance, diseaseSaves.contains(instance.id()));
      }
    }
    return context.events.stream().map(EncounterCommands::environmentAudit).toList();
  }

  private static CampaignCommands.Event environmentAudit(PendingEvent event) {
    return new CampaignCommands.Event(
        "SceneEnvironmentEvent",
        event.gameSeconds(),
        CampaignCommands.Audience.valueOf(event.audience()),
        Map.of("eventType", event.type(), "data", event.payload()),
        event.recipient());
  }

  private Context clockScene(
      UUID campaign,
      UUID actor,
      long end,
      SettingsView effective,
      ContentSet content,
      List<AfflictionStore.Activation> due) {
    var participants =
        due.stream()
            .filter(row -> row.encounter() == null)
            .map(AfflictionStore.Activation::target)
            .distinct()
            .toList();
    return campaignContext(campaign, actor, end, effective, content, participants);
  }

  private Context campaignContext(
      UUID campaign,
      UUID actor,
      long end,
      SettingsView effective,
      ContentSet content,
      List<UUID> participants) {
    var table =
        new Table(
            campaign,
            campaign,
            "",
            EncounterState.Phase.ACTIVE,
            1,
            null,
            com.github.sbadolankaur.rpg.engine.combat.TurnBudget.start(),
            0L);
    var scene = new Context(table, actor, end, 0L, effective, content, sceneEntries(participants));
    scene.scene = true;
    return scene;
  }

  private CampaignCommands.Change resolveSceneAction(
      UUID campaign,
      UUID scene,
      UUID actor,
      Envelope envelope,
      CampaignCommands.Clock clock,
      SceneAction saved,
      Window window,
      String option) {
    var entries = sceneEntries(saved.subjectIds());
    var table =
        new Table(
            scene,
            campaign,
            "",
            EncounterState.Phase.ACTIVE,
            1,
            saved.cast() == null ? null : saved.cast().actor(),
            com.github.sbadolankaur.rpg.engine.combat.TurnBudget.start(),
            clock.version());
    var context =
        new Context(
            table,
            actor,
            clock.gameSeconds(),
            clock.version(),
            settings.pinned(saved.settings()),
            contentPacks.openPinned(saved.packHashes()),
            entries);
    context.scene = true;
    context.mappedLighting = Boolean.TRUE.equals(saved.mappedLighting());
    context.disableUndo();
    context.restoreSpellPaymentsForReplay(saved.payments());
    context.stage = true;
    context.rootActionId = window == null ? envelope.actionId() : window.openedBy();
    context.resuming = window != null;
    var continuation =
        window == null ? saved.replay() : saved.replay().answer(window.prompt(), option);
    var outcome =
        ReactionReplay.run(
            saved.cast() == null ? "scene environment" : "scene spell",
            continuation,
            random,
            engine -> {
              context.replay = engine;
              CombatEffects.expire(context, null, ConditionInstance.Boundary.CLOCK);
              saved.resolve(context);
              return context;
            });
    var result = new LinkedHashMap<String, Object>();
    result.put("sceneId", scene);
    var audit = new ArrayList<CampaignCommands.Event>();
    if (window != null) {
      result.put("reactionWindowId", window.id());
      audit.add(
          new CampaignCommands.Event(
              saved.eventType(),
              clock.gameSeconds(),
              CampaignCommands.Audience.DM,
              Map.of(
                  "sceneId",
                  scene,
                  "eventType",
                  "ReactionAnswered",
                  "deciderId",
                  window.prompt().decider(),
                  "choice",
                  option == null ? "pass" : option)));
    }
    boolean pending = outcome.pending() != null;
    int read = 0;
    for (var event : context.events) {
      if (event.auditedDuringPause()) {
        if (read++ < saved.audited()) continue;
      } else if (pending) continue;
      if (event.recipient() != null) {
        String type = event.type().equals("CounterspellAlert") ? event.type() : saved.eventType();
        audit.add(
            new CampaignCommands.Event(
                type,
                event.gameSeconds(),
                CampaignCommands.Audience.PLAYERS,
                Map.of("sceneId", scene, "eventType", event.type(), "data", event.payload()),
                event.recipient()));
      } else {
        audit.add(
            new CampaignCommands.Event(
                saved.eventType(),
                event.gameSeconds(),
                CampaignCommands.Audience.valueOf(event.audience()),
                Map.of("sceneId", scene, "eventType", event.type(), "data", event.payload())));
      }
    }
    criticalWarnings(scene, context.criticalWarnings, saved.auditedWarnings());
    if (!pending) {
      context.flush();
      if (window != null) closeReaction(window);
      result.putAll(context.result);
      for (var point : outcome.depthLimits())
        audit.add(
            new CampaignCommands.Event(
                saved.eventType(),
                clock.gameSeconds(),
                CampaignCommands.Audience.DM,
                Map.of("sceneId", scene, "eventType", "ReactionDepthLimit", "point", point)));
      return new CampaignCommands.Change(
          context.seconds,
          saved.cast() == null ? "SceneEnvironmentResolved" : "SceneSpellResolved",
          CampaignCommands.Audience.DM,
          result,
          result,
          context.settingsRead,
          audit);
    }
    context.persistSpellPayments(table);
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    UUID id = window == null ? ServerIds.at(now.toInstant()) : window.id();
    var next =
        new SceneAction(
            saved.cast(),
            saved.subjectIds(),
            saved.settings(),
            saved.packHashes(),
            outcome.continuation(),
            read,
            context.criticalWarnings.size(),
            context.spellPayments(),
            saved.hazard(),
            saved.affliction(),
            saved.hazardCheck(),
            saved.afflictionChange(),
            saved.poison(),
            saved.mappedLighting());
    var reaction =
        new Window(
            id,
            campaign,
            null,
            context.rootActionId,
            outcome.pending(),
            json.valueToTree(next),
            clock.version() + 1,
            window == null ? now : window.createdAt(),
            scene);
    if (window == null) reactions.open(reaction);
    else reactions.advance(window, reaction);
    result.put("reactionWindowId", id);
    result.put("awaitingReaction", id);
    result.put("reaction", ReactionView.of(reaction));
    return new CampaignCommands.Change(
        clock.gameSeconds(),
        "ReactionOpened",
        CampaignCommands.Audience.DM,
        Map.of("sceneId", scene, "reactionWindowId", id),
        result,
        context.settingsRead,
        audit);
  }

  private record SceneAction(
      CombatSpellcasting.Cast cast,
      List<UUID> subjectIds,
      JsonNode settings,
      List<String> packHashes,
      ReactionReplay.Continuation replay,
      int audited,
      int auditedWarnings,
      SpellPayments payments,
      Encounters.HazardInput hazard,
      CombatAfflictions.Start affliction,
      HazardInteractions.Check hazardCheck,
      CombatAfflictions.Change afflictionChange,
      CombatPoisons.Exposure poison,
      Boolean mappedLighting) {
    void resolve(Context context) {
      if (cast != null) CombatSpellcasting.resolve(context, cast);
      else if (hazard != null) EncounterHazards.trigger(context, hazard);
      else if (hazardCheck != null) HazardInteractions.resolve(context, hazardCheck);
      else if (afflictionChange != null) CombatAfflictions.change(context, afflictionChange);
      else if (poison != null) CombatPoisons.expose(context, poison);
      else CombatAfflictions.start(context, affliction);
    }

    String eventType() {
      return cast == null ? "SceneEnvironmentEvent" : "SceneSpellEvent";
    }
  }

  public Reply create(UUID campaign, UUID actor, Envelope envelope, String name) {
    return create(campaign, actor, envelope, name, false);
  }

  public Reply create(UUID campaign, UUID actor, Envelope envelope, String name, boolean inLair) {
    return create(campaign, actor, envelope, name, inLair, null);
  }

  public Reply create(
      UUID campaign, UUID actor, Envelope envelope, String name, boolean inLair, UUID mapId) {
    return create(campaign, actor, envelope, name, inLair, mapId, null, null);
  }

  public Reply create(
      UUID campaign,
      UUID actor,
      Envelope envelope,
      String name,
      boolean inLair,
      UUID mapId,
      String soundId,
      String endSoundId) {
    campaigns.requireDm(campaign, actor);
    String title = name == null ? "" : name.strip();
    if (title.isEmpty() || title.codePointCount(0, title.length()) > 80) throw invalid();
    Object details =
        mapId != null
            ? Map.of("name", title, "inLair", inLair, "mapId", mapId)
            : inLair ? Map.of("name", title, "inLair", true) : title;
    return campaignCommands.run(
        campaign,
        actor,
        envelope,
        CampaignCommands.Kind.ENCOUNTER_CREATE,
        soundId == null && endSoundId == null
            ? details
            : new SoundChoices(details, soundId, endSoundId),
        clock -> {
          UUID id = ServerIds.at(Instant.now());
          if (mapId != null && maps.ready(campaign, mapId).isEmpty())
            throw CombatSpellcasting.invalid("mapId", "UNKNOWN_VALUE");
          store.create(campaign, id, title, inLair, mapId);
          if (soundId != null || endSoundId != null)
            ambience.encounterChoice(campaign, id, soundId, endSoundId);
          return CampaignCommands.Change.unchanged(clock, Map.of("encounterId", id));
        });
  }

  private record SoundChoices(Object request, String soundId, String endSoundId) {}

  @Transactional
  Reply run(
      UUID campaign,
      UUID encounter,
      UUID actor,
      Envelope envelope,
      String command,
      Object request,
      boolean needsSession,
      Consumer<Context> resolve) {
    return runCommand(
        campaign, encounter, actor, envelope, command, request, needsSession, resolve, null);
  }

  @Transactional
  Reply runMappedMove(
      UUID campaign,
      UUID encounter,
      UUID actor,
      Envelope envelope,
      MappedEncounters.Move move,
      MappedEncounters.PreparedRoute prepared) {
    return runCommand(
        campaign,
        encounter,
        actor,
        envelope,
        "moves",
        move,
        true,
        context -> MappedEncounters.resolveMove(context, move, null),
        prepared);
  }

  private Reply runCommand(
      UUID campaign,
      UUID encounter,
      UUID actor,
      Envelope envelope,
      String command,
      Object request,
      boolean needsSession,
      Consumer<Context> resolve,
      MappedEncounters.PreparedRoute prepared) {
    campaigns.requireDm(campaign, actor);
    var clock = clocks.clock(campaign, true);
    var table = require(campaign, encounter, true);
    if (envelope.actionId() == null || envelope.expectedVersion() < 0) throw invalid();
    byte[] hash = mac.sign("encounter-action:" + command, json.writeValueAsString(request));
    var previous = store.action(encounter, envelope.actionId());
    if (previous.isPresent()) {
      var saved = previous.get();
      if (!actor.equals(saved.actor()) || !MessageDigest.isEqual(hash, saved.hash())) {
        throw new CampaignException(Code.IDEMPOTENCY_KEY_CONFLICT);
      }
      return new Reply(saved.version(), saved.result(), true);
    }
    campaignCommands.requireRestIdle(campaign);
    if (reactions.forEncounter(campaign, encounter).isPresent()
        || ("start".equals(command) && reactions.campaignHasWindow(campaign)))
      throw new CampaignException(Code.REACTION_PENDING);
    if (table.version() != envelope.expectedVersion())
      throw new CampaignException(Code.ENCOUNTER_VERSION_CONFLICT);
    if (needsSession
        && campaigns.requireDm(campaign, actor).sessionState() != CampaignView.SessionState.ACTIVE)
      throw new CampaignException(Code.SESSION_NOT_ACTIVE);

    var context =
        new Context(
            table,
            actor,
            clock.gameSeconds(),
            clock.version(),
            settings.effective(campaign, actor),
            roster.content(campaign, actor),
            store.entries(encounter));
    if ("start".equals(command) && table.phase() == Phase.SETUP)
      checkpoints.save(campaign, null, "before-encounter", null, clock.gameSeconds());
    context.preparedRoute = prepared;
    context.rootActionId = envelope.actionId();
    context.quiet = request instanceof CombatOverrides.Correction correction && correction.quiet();
    capturePlayerViews(context);
    var transition = table.mapId() != null ? TurnTransition.forCommand(command, request) : null;
    boolean endTurn = "end-turn".equals(command);
    boolean deathSave = "death-saves".equals(command);
    boolean turnUnholy =
        request instanceof CombatFeatures.Use use
            && CombatFeatures.TURN_THE_UNHOLY.equals(use.featureKey());
    if (request instanceof Attack
        || request instanceof ManualMove
        || request instanceof MappedEncounters.Move
        || request instanceof Check
        || request instanceof CombatSpellcasting.Cast
        || request instanceof CombatSpellcasting.Concentration
        || request instanceof CombatSpellcasting.Support
        || request instanceof CombatSpellcasting.ApplyRoll
        || request instanceof CombatSpellcasting.CompleteDelayed
        || request instanceof CombatSpellcasting.TriggerReadied
        || request instanceof MonsterLairs.Use
        || request instanceof MonsterActions.Use
        || request instanceof Encounters.FallInput
        || request instanceof CombatPoisons.Exposure
        || request instanceof HazardInteractions.Check
        || request instanceof Encounters.HazardInput
        || request instanceof CombatAfflictions.Start
        || transition != null
        || endTurn
        || deathSave
        || turnUnholy) {
      var pinned =
          new RecordedAction(
              request instanceof Attack attack ? attack : null,
              request instanceof ManualMove move ? move : null,
              request instanceof Check check ? check : null,
              endTurn ? (UUID) request : null,
              deathSave ? (UUID) request : null,
              turnUnholy ? (CombatFeatures.Use) request : null,
              json.valueToTree(context.effective.values()),
              context.content.packHashes(),
              ReactionReplay.Continuation.empty(),
              0,
              0,
              request instanceof CombatSpellcasting.Cast cast ? cast : null,
              null,
              request instanceof CombatSpellcasting.Concentration focus ? focus : null,
              request instanceof CombatSpellcasting.Support support ? support : null,
              request instanceof CombatSpellcasting.ApplyRoll application ? application : null,
              request instanceof CombatSpellcasting.CompleteDelayed completion ? completion : null,
              request instanceof CombatSpellcasting.TriggerReadied trigger ? trigger : null,
              endTurn && request == null,
              request instanceof MonsterLairs.Use lair ? lair : null,
              request instanceof MonsterActions.Use monsterAction ? monsterAction : null,
              request instanceof Encounters.FallInput fall ? fall : null,
              request instanceof Encounters.HazardInput hazard ? hazard : null,
              request instanceof CombatAfflictions.Start affliction ? affliction : null,
              request instanceof HazardInteractions.Check hazardCheck ? hazardCheck : null,
              request instanceof CombatPoisons.Exposure poison ? poison : null,
              request instanceof MappedEncounters.Move move ? move : null,
              mappedHazardsEnabled ? Boolean.TRUE : null,
              mappedLightingEnabled ? Boolean.TRUE : null,
              transition,
              null);
      return resolveReactionAction(context, envelope, hash, pinned, null, null);
    }
    if (!"overrides".equals(command)
        || !(request instanceof CombatOverrides.Correction correction)
        || correction.kind() != CombatOverrides.Kind.UNDO_LAST) {
      CombatEffects.expire(context, null, ConditionInstance.Boundary.CLOCK);
    }
    resolve.accept(context);
    if (context.captureUndo) CombatEffects.expire(context, null, ConditionInstance.Boundary.CLOCK);
    return commit(context, envelope, hash, table, clock.gameSeconds(), 0, 0);
  }

  private Reply commit(
      Context context,
      Envelope envelope,
      byte[] hash,
      Table table,
      long secondsBefore,
      int auditedEvents,
      int auditedWarnings) {
    UUID encounter = table.id();
    if (table.phase() == Phase.SETUP
        && context.table.phase() != Phase.SETUP
        && context.table.phase() != Phase.FINISHED) {
      ambience.encounterStarted(table.campaign(), encounter);
      context.result("soundStateChanged", true);
    }
    if (table.phase() != Phase.FINISHED
        && context.table.phase() == Phase.FINISHED
        && ambience.encounterEnded(table.campaign(), encounter))
      context.result("soundStateChanged", true);
    if (table.mapId() != null && !context.triggerSteps.isEmpty()) {
      var cues =
          mapTriggers.entered(table.campaign(), table.mapId(), encounter, context.triggerSteps);
      if (!cues.isEmpty()) context.result("triggerCues", cues);
    }
    long version = Math.incrementExact(table.version());
    JsonNode result = json.valueToTree(context.result);
    store.action(
        encounter,
        envelope.actionId(),
        context.commandActor,
        hash,
        result,
        json.valueToTree(context.settingsRead),
        version);
    int lastDmEvent = context.lastDmEvent();
    int seen = 0;
    for (int position = 0; position < context.events.size(); position++) {
      var event = context.events.get(position);
      if (event.auditedDuringPause() && seen++ < auditedEvents) continue;
      var payload = json.<tools.jackson.databind.node.ObjectNode>valueToTree(event.payload());
      if (position == lastDmEvent && context.captureUndo) {
        payload.set("actionPreimage", json.valueToTree(context.undo(table, secondsBefore)));
      }
      store.event(
          encounter,
          envelope.actionId(),
          event.gameSeconds(),
          event.round(),
          event.type(),
          event.audience(),
          event.recipient(),
          payload);
    }
    store.update(context.table, version);
    if (running(table.phase()) != running(context.table.phase())) {
      if (running(context.table.phase())) {
        store.bindCurrentPlace(table.campaign(), encounter);
        campaignCommands.closeRestPlanning(table.campaign());
      }
      store.signalActivity(table.campaign());
    }
    if (context.seconds != secondsBefore) {
      clocks.updateClock(
          table.campaign(),
          secondsBefore,
          context.seconds,
          Math.incrementExact(context.clockVersion));
    }
    publishPlayerChanges(context, table, envelope.actionId(), secondsBefore);
    criticalWarnings(encounter, context.criticalWarnings, auditedWarnings);
    return new Reply(version, result, false);
  }

  private void capturePlayerViews(Context context) {
    if (!livePlayerView || context.quiet || !running(context.table.phase())) return;
    for (UUID viewer : store.playerIds(context.table.campaign())) {
      context.playerViews.put(viewer, PlayerViewFilter.project(context, viewer, Map.of()));
    }
  }

  private void publishPlayerChanges(Context context, Table table, UUID action, long secondsBefore) {
    if (!running(context.table.phase())) return;
    for (var view : context.playerViews.entrySet()) {
      UUID viewer = view.getKey();
      var current = PlayerViewFilter.project(context, viewer, Map.of());
      var visible = PlayerCombatLog.visibleRows(current);
      boolean viewChanged = !current.equals(view.getValue());
      boolean signaled = false;
      for (var event : context.events) {
        if (!event.audience().equals("DM")) continue;
        var data = json.<JsonNode>valueToTree(event.payload());
        boolean undo =
            event.type().equals("ActionUndone") || event.type().equals("CorrectionUndone");
        String line =
            undo && viewChanged && !data.path("quiet").asBoolean()
                ? "The DM undid the last action."
                : PlayerCombatLog.line(event.type(), data, visible);
        if (line == null) continue;
        store.event(
            table.id(),
            action,
            event.gameSeconds(),
            event.round(),
            "PlayerCombatLine",
            "PLAYERS",
            viewer,
            json.valueToTree(Map.of("text", line)));
        signaled = true;
      }
      if (!signaled && (viewChanged || context.seconds != secondsBefore)) {
        store.signalPlayerActivity(table.id(), viewer);
      }
    }
  }

  private static boolean running(EncounterState.Phase phase) {
    return phase == EncounterState.Phase.INITIATIVE || phase == EncounterState.Phase.ACTIVE;
  }

  private static void criticalWarnings(UUID encounter, List<Warning> warnings, int alreadyLogged) {
    var fresh = List.copyOf(warnings.subList(alreadyLogged, warnings.size()));
    if (!fresh.isEmpty())
      afterCommit(
          () ->
              fresh.forEach(
                  warning ->
                      LOG.warn(
                          "critical_not_applied encounter_id={} term_label={} term_source={}",
                          encounter,
                          safeLog(warning.label()),
                          safeLog(warning.source()))));
  }

  private static void afterCommit(Runnable effect) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            effect.run();
          }
        });
  }

  @Transactional(readOnly = true)
  public ReactionView reaction(UUID campaign, UUID encounter, UUID actor) {
    campaigns.requireDm(campaign, actor);
    require(campaign, encounter, false);
    return reactions.forEncounter(campaign, encounter).map(ReactionView::of).orElse(null);
  }

  @Transactional
  public Reply answer(
      UUID campaign, UUID windowId, UUID actor, Envelope envelope, ReactionAnswer answer) {
    boolean dm = playerReactions.isDm(campaign, actor, answer);
    if (envelope.actionId() == null || envelope.expectedVersion() < 0 || answer == null)
      throw invalid();
    if (answer.reason() != null
        && answer.reason().codePointCount(0, answer.reason().length()) > 200) throw invalid();
    byte[] hash = mac.sign("encounter-reaction:" + windowId, json.writeValueAsString(answer));
    var clock = clocks.clock(campaign, true);
    var receipt = store.reactionAction(campaign, windowId, envelope.actionId());
    if (receipt.isPresent()) {
      if (!dm)
        playerReactions.requireOwner(
            campaign,
            UUID.fromString(receipt.get().result().path("encounterId").asString()),
            answer.deciderId(),
            actor);
      return replay(receipt.get(), actor, hash);
    }
    var window =
        reactions
            .findEncounterWindow(campaign, windowId)
            .orElseThrow(
                () ->
                    new CampaignException(
                        dm ? Code.REACTION_OPTION_INVALID : Code.REACTION_NOT_PERMITTED));
    var table = require(campaign, window.encounter(), true);
    if (!dm) {
      playerReactions.requireOwner(campaign, table.id(), answer.deciderId(), actor);
      if (!window.prompt().decider().equals(answer.deciderId()))
        throw new CampaignException(Code.REACTION_NOT_PERMITTED);
      playerReactions.requireVisibleChoice(window, actor, answer.optionKey());
    }
    var previous = store.action(table.id(), envelope.actionId());
    if (previous.isPresent()) return replay(previous.get(), actor, hash);
    if (table.version() != envelope.expectedVersion()
        || window.version() != envelope.expectedVersion())
      throw new CampaignException(Code.ENCOUNTER_VERSION_CONFLICT);

    if (answer.kind() == AnswerKind.CANCEL) {
      var context =
          new Context(table, actor, clock.gameSeconds(), clock.version(), null, null, List.of());
      context.disableUndo();
      context.result("encounterId", table.id());
      context.result("reactionWindowId", window.id());
      context.result("outcome", "cancelled");
      var event = new LinkedHashMap<String, Object>();
      event.put("windowId", window.id());
      event.put("openedByActionId", window.openedBy());
      if (answer.reason() != null) event.put("reason", answer.reason());
      context.dm("ActionCancelled", event);
      closeReaction(window);
      afterCommit(() -> LOG.info("reaction.cancelled window={} principal={}", window.id(), actor));
      return commit(context, envelope, hash, table, clock.gameSeconds(), 0, 0);
    }

    var prompt = window.prompt();
    boolean followUp = answer.kind() == AnswerKind.FOLLOW_UP;
    if (!prompt.decider().equals(answer.deciderId())
        || prompt.followUp() != followUp
        || !prompt.permits(answer.optionKey()))
      throw new CampaignException(Code.REACTION_OPTION_INVALID);
    var saved = json.treeToValue(window.continuation(), RecordedAction.class);
    var context =
        new Context(
            table,
            dm ? actor : playerReactions.dm(campaign),
            clock.gameSeconds(),
            clock.version(),
            settings.pinned(saved.settings()),
            contentPacks.openPinned(saved.packHashes()),
            store.entries(table.id()));
    context.commandActor = actor;
    capturePlayerViews(context);
    var decision = new LinkedHashMap<String, Object>();
    decision.put("windowId", window.id());
    decision.put("deciderId", prompt.decider());
    decision.put("principalId", actor);
    decision.put("point", prompt.point());
    decision.put("choice", answer.optionKey() == null ? "pass" : answer.optionKey());
    context.dm("ReactionAnswered", decision);
    afterCommit(
        () ->
            LOG.info(
                "reaction.answered window={} decider={} option={} principal={}",
                windowId,
                prompt.decider(),
                decision.get("choice"),
                actor));
    return resolveReactionAction(context, envelope, hash, saved, window, answer.optionKey());
  }

  private static Reply replay(EncounterStore.Replay saved, UUID actor, byte[] hash) {
    if (!actor.equals(saved.actor()) || !MessageDigest.isEqual(hash, saved.hash()))
      throw new CampaignException(Code.IDEMPOTENCY_KEY_CONFLICT);
    return new Reply(saved.version(), saved.result(), true);
  }

  private Reply resolveReactionAction(
      Context context,
      Envelope envelope,
      byte[] hash,
      RecordedAction saved,
      Window window,
      String option) {
    context.restoreSpellPaymentsForReplay(saved.spellPayments());
    context.automaticHazards = Boolean.TRUE.equals(saved.automaticHazards());
    context.mappedLighting = Boolean.TRUE.equals(saved.automaticLighting());
    Table table = context.table;
    long secondsBefore = context.seconds;
    var continuation =
        window == null ? saved.replay() : saved.replay().answer(window.prompt(), option);
    context.stage = true;
    context.rootActionId = window == null ? envelope.actionId() : window.openedBy();
    context.resuming = window != null;
    var outcome =
        ReactionReplay.run(
            saved.name(),
            continuation,
            random,
            engine -> {
              context.replay = engine;
              CombatEffects.expire(context, null, ConditionInstance.Boundary.CLOCK);
              saved.resolve(context);
              CombatEffects.expire(context, null, ConditionInstance.Boundary.CLOCK);
              return context;
            });
    if (outcome.pending() == null) {
      context.flush();
      if (window != null) {
        closeReaction(window);
        context.result("reactionWindowId", window.id());
        context.result("encounterId", table.id());
      }
      for (var point : outcome.depthLimits()) {
        context.dm("ReactionDepthLimit", Map.of("point", point));
        afterCommit(
            () -> {
              metrics.counter("reaction.depth_limit").increment();
              LOG.warn("reaction.depth_limit encounter={} point={}", table.id(), point);
            });
      }
      return commit(
          context,
          envelope,
          hash,
          table,
          secondsBefore,
          saved.auditedEvents(),
          saved.auditedWarnings());
    }

    long version = Math.incrementExact(table.version());
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    UUID id = window == null ? ServerIds.at(now.toInstant()) : window.id();
    int audited = (int) context.events.stream().filter(PendingEvent::auditedDuringPause).count();
    var record =
        new RecordedAction(
            saved.action(),
            saved.move(),
            saved.check(),
            saved.endTurn(),
            saved.deathSave(),
            saved.feature(),
            saved.settings(),
            saved.packHashes(),
            outcome.continuation(),
            audited,
            context.criticalWarnings.size(),
            saved.cast(),
            context.spellPayments(),
            saved.concentration(),
            saved.support(),
            saved.applyRoll(),
            saved.completeDelayed(),
            saved.triggerReadied(),
            saved.lairEnd(),
            saved.lair(),
            saved.monsterAction(),
            saved.fall(),
            saved.hazard(),
            saved.affliction(),
            saved.hazardCheck(),
            saved.poison(),
            saved.mappedMove(),
            saved.automaticHazards(),
            saved.automaticLighting(),
            saved.transition(),
            context.mappedPath);
    var next =
        new Window(
            id,
            table.campaign(),
            table.id(),
            window == null ? envelope.actionId() : window.openedBy(),
            outcome.pending(),
            json.valueToTree(record),
            version,
            window == null ? now : window.createdAt());
    JsonNode result =
        json.valueToTree(
            Map.of(
                "reactionWindowId",
                id,
                "encounterId",
                table.id(),
                "awaitingReaction",
                id,
                "reaction",
                ReactionView.of(next)));
    store.action(
        table.id(),
        envelope.actionId(),
        context.commandActor,
        hash,
        result,
        json.valueToTree(context.settingsRead),
        version);
    int seen = 0;
    for (var event : context.events) {
      if (event.auditedDuringPause() && seen++ >= saved.auditedEvents()
          || "ReactionAnswered".equals(event.type())) {
        store.event(
            table.id(),
            envelope.actionId(),
            event.gameSeconds(),
            event.round(),
            event.type(),
            event.audience(),
            event.recipient(),
            json.valueToTree(event.payload()));
      }
    }
    store.event(
        table.id(),
        envelope.actionId(),
        secondsBefore,
        table.round(),
        "ReactionOpened",
        "DM",
        null,
        json.valueToTree(
            Map.of(
                "windowId",
                id,
                "point",
                next.prompt().point(),
                "depth",
                next.prompt().frames().size())));
    if (window == null) reactions.open(next);
    else reactions.advance(window, next);
    store.update(context.persistSpellPayments(table), version);
    criticalWarnings(table.id(), context.criticalWarnings, saved.auditedWarnings());
    afterCommit(
        () -> {
          metrics.counter("reaction.opened").increment();
          LOG.info(
              "reaction.opened encounter={} window={} point={}",
              table.id(),
              id,
              next.prompt().point());
        });
    return new Reply(version, result, false);
  }

  private void closeReaction(Window window) {
    reactions.close(window);
    afterCommit(
        () ->
            metrics
                .timer("reaction.open_seconds")
                .record(Duration.between(window.createdAt(), OffsetDateTime.now(ZoneOffset.UTC))));
  }

  private record RecordedAction(
      Attack action,
      ManualMove move,
      Check check,
      UUID endTurn,
      UUID deathSave,
      CombatFeatures.Use feature,
      JsonNode settings,
      List<String> packHashes,
      ReactionReplay.Continuation replay,
      int auditedEvents,
      int auditedWarnings,
      CombatSpellcasting.Cast cast,
      SpellPayments spellPayments,
      CombatSpellcasting.Concentration concentration,
      CombatSpellcasting.Support support,
      CombatSpellcasting.ApplyRoll applyRoll,
      CombatSpellcasting.CompleteDelayed completeDelayed,
      CombatSpellcasting.TriggerReadied triggerReadied,
      boolean lairEnd,
      MonsterLairs.Use lair,
      MonsterActions.Use monsterAction,
      Encounters.FallInput fall,
      Encounters.HazardInput hazard,
      CombatAfflictions.Start affliction,
      HazardInteractions.Check hazardCheck,
      CombatPoisons.Exposure poison,
      MappedEncounters.Move mappedMove,
      Boolean automaticHazards,
      Boolean automaticLighting,
      TurnTransition transition,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          List<Cell> mappedPath) {
    String name() {
      if (transition != null) return transition.command();
      if (cast != null) return "spell";
      if (concentration != null) return "concentration";
      if (support != null) return "spell-support";
      if (applyRoll != null) return "spell-roll-applications";
      if (completeDelayed != null) return "spell-completions";
      if (triggerReadied != null) return "readied-spell-triggers";
      if (action != null) return "attack";
      if (move != null || mappedMove != null) return "move";
      if (lair != null) return "lair-actions";
      if (monsterAction != null) return "monster-actions";
      if (fall != null) return "falls";
      if (hazard != null) return "hazard-triggers";
      if (hazardCheck != null) return "hazard-checks";
      if (poison != null) return "poison-exposures";
      if (affliction != null) return "afflictions";
      if (check != null) return check.save() ? "save" : "check";
      if (feature != null) return "turn-unholy";
      return endTurn != null || lairEnd ? "end-turn" : "death-save";
    }

    void resolve(Context context) {
      if (transition != null) transition.resolve(context);
      else if (cast != null) CombatSpellcasting.resolve(context, cast);
      else if (concentration != null) SpellFocus.resolve(context, concentration);
      else if (support != null) CombatSpellcasting.support(context, support);
      else if (applyRoll != null) CombatSpellcasting.applyRoll(context, applyRoll);
      else if (completeDelayed != null)
        CombatSpellcasting.completeDelayed(context, completeDelayed);
      else if (triggerReadied != null) CombatSpellcasting.triggerReadied(context, triggerReadied);
      else if (action != null) CombatActions.resolveAttack(context, action);
      else if (move != null) CombatActions.resolveManualMove(context, move);
      else if (mappedMove != null) MappedEncounters.resolveMove(context, mappedMove, mappedPath);
      else if (lair != null) MonsterLairs.execute(context, lair);
      else if (monsterAction != null) MonsterActions.run(context, monsterAction);
      else if (fall != null) CombatEnvironment.fall(context, fall, "dm");
      else if (hazard != null) EncounterHazards.trigger(context, hazard);
      else if (hazardCheck != null) HazardInteractions.resolve(context, hazardCheck);
      else if (poison != null) CombatPoisons.expose(context, poison);
      else if (affliction != null) CombatAfflictions.start(context, affliction);
      else if (check != null) CombatActions.resolveCheck(context, check);
      else if (feature != null) CombatFeatures.use(context, feature);
      else if (endTurn != null || lairEnd) Encounters.resolveEndTurn(context, endTurn);
      else Encounters.resolveExplicitDeathSave(context, deathSave);
    }
  }

  private record TurnTransition(
      String command, List<UUID> surprised, Encounters.Tie ties, UUID removed) {
    static TurnTransition forCommand(String command, Object request) {
      return switch (command) {
        case "start" ->
            new TurnTransition(
                command, ((List<?>) request).stream().map(UUID.class::cast).toList(), null, null);
        case "initiative-ties" -> new TurnTransition(command, null, (Encounters.Tie) request, null);
        case "remove-combatant" -> new TurnTransition(command, null, null, (UUID) request);
        default -> null;
      };
    }

    void resolve(Context context) {
      switch (command) {
        case "start" -> Encounters.resolveStart(context, surprised);
        case "initiative-ties" -> Encounters.resolveTies(context, ties);
        case "remove-combatant" -> Encounters.resolveRemove(context, removed);
        default -> throw new IllegalStateException("Unknown recorded turn transition " + command);
      }
    }
  }

  public record ReactionView(UUID id, long version, Prompt prompt) {
    static ReactionView of(Window window) {
      return new ReactionView(window.id(), window.version(), window.prompt());
    }
  }

  public enum AnswerKind {
    ANSWER,
    FOLLOW_UP,
    CANCEL
  }

  public record ReactionAnswer(AnswerKind kind, UUID deciderId, String optionKey, String reason) {
    public ReactionAnswer {
      if (kind == null
          || (kind == AnswerKind.CANCEL
              ? deciderId != null || optionKey != null
              : deciderId == null
                  || reason != null
                  || kind == AnswerKind.FOLLOW_UP && optionKey == null)) throw invalid();
    }
  }

  private static String safeLog(String text) {
    return text == null ? "" : text.replace('\r', ' ').replace('\n', ' ');
  }

  @Transactional(readOnly = true)
  public MappedEncounters.Preview mapPreview(
      UUID campaign, UUID encounter, UUID actor, MappedEncounters.Move move) {
    return MappedEncounters.preview(mapContext(campaign, encounter, actor), move);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  JavaPathfinder.Query mapReachQuery(UUID campaign, UUID encounter, UUID actor, UUID combatant) {
    return MappedEncounters.reachQuery(mapContext(campaign, encounter, actor), combatant);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  JavaPathfinder.Query prepareMappedMove(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, MappedEncounters.Move move) {
    var context = mapContext(campaign, encounter, actor);
    if (envelope.actionId() == null
        || context.table.version() != envelope.expectedVersion()
        || store.action(encounter, envelope.actionId()).isPresent()
        || reactions.forEncounter(campaign, encounter).isPresent()) return null;
    try {
      return MappedEncounters.moveQuery(context, move);
    } catch (CampaignException requiresLockedState) {
      // The encounter command owns the public refusal and applies clock expiry under its lock.
      return null;
    }
  }

  Context mapContext(UUID campaign, UUID encounter, UUID actor) {
    campaigns.requireDm(campaign, actor);
    var table = require(campaign, encounter, false);
    var clock = clocks.clock(campaign, false);
    return new Context(
        table,
        actor,
        clock.gameSeconds(),
        clock.version(),
        settings.effective(campaign, actor),
        roster.content(campaign, actor),
        store.entries(encounter));
  }

  long gameSeconds(UUID campaign) {
    return clocks.clock(campaign, false).gameSeconds();
  }

  Table require(UUID campaign, UUID encounter, boolean lock) {
    return store
        .find(campaign, encounter, lock)
        .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  static CampaignException invalid() {
    return new CampaignException(Code.VALIDATION_FAILED);
  }

  private record SpellPayments(
      com.github.sbadolankaur.rpg.engine.combat.TurnBudget turnBefore,
      Map<UUID, SpellPayment> before,
      Map<UUID, List<Item>> materialBefore,
      Map<UUID, Vitals> focusBefore) {}

  private record SpellPayment(
      Map<Integer, Integer> slots,
      com.github.sbadolankaur.rpg.engine.spell.SpellTurn history,
      boolean reactionAvailable) {}

  final class Context {
    Table table;
    long seconds;
    UUID rootActionId;
    UUID spellEffectSource;

    /** Set while a creature tries to escape an Adhesive grapple: its checks have disadvantage. */
    String escapeDisadvantage;

    private int spellCasts;
    private int damageInstances;
    int lastDamage;
    UUID chosenItem;
    final long clockVersion;
    MappedEncounters.PreparedRoute preparedRoute;
    List<Cell> mappedPath;
    final List<MapTriggers.Step> triggerSteps = new ArrayList<>();
    private final Map<UUID, EncounterUndo.Snapshot> originals = new LinkedHashMap<>();
    private boolean captureUndo = true;
    private final UUID actor;
    private UUID commandActor;
    private final SettingsView effective;
    final ContentSet content;
    final EncounterGeometry geometry;
    private BattleMapStore.SquareTraits mapSquareTraits;

    BattleMapStore.SquareTraits mapSquareTraits() {
      if (mapSquareTraits == null)
        mapSquareTraits =
            maps.squareTraits(maps.ready(table.campaign(), table.mapId()).orElseThrow());
      return mapSquareTraits;
    }

    com.github.sbadolankaur.rpg.engine.grid.CostGrid terrain() {
      return mapSquareTraits().movement();
    }

    final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final Map<UUID, Creature> profiles = new HashMap<>();
    private final Map<UUID, PlayerViewFilter.Table> playerViews = new LinkedHashMap<>();
    private boolean quiet;
    private final Map<UUID, Vitals> pendingVitals = new HashMap<>();
    private Map<UUID, FallStore.Event> pendingFalls;
    private final Map<UUID, HazardInstance> pendingHazards = new HashMap<>();
    private Map<UUID, HazardStore.MapPlacement> mappedHazards;
    private Map<UUID, HazardStore.Trap> traps;
    boolean automaticHazards;
    private boolean mappedLighting = mappedLightingEnabled;
    private MappedSight sight;
    private long sightSeconds = -1;
    private List<SpellLightStore.Effect> activeSpellLights;
    private long spellLightSeconds = -1;
    Point lightPoint;

    boolean mappedLightSourcesEnabled() {
      return mappedLighting && table.mapId() != null;
    }

    boolean observesSpellLight() {
      return mappedLighting || activeSpellLights != null;
    }

    List<SpellLightStore.Effect> spellLights() {
      if (activeSpellLights == null || spellLightSeconds != seconds) {
        if (activeSpellLights == null || seconds < spellLightSeconds) {
          activeSpellLights = new ArrayList<>(spellLight.active(table.campaign(), seconds));
        } else {
          activeSpellLights.removeIf(effect -> effect.endsAt() <= seconds);
        }
        spellLightSeconds = seconds;
      }
      return activeSpellLights;
    }

    void addSpellLight(SpellLightStore.Effect effect) {
      spellLights().add(effect);
      disableUndo();
      write(() -> spellLight.add(table.campaign(), effect));
      lightingChanged();
    }

    void removeSpellLight(UUID id) {
      if (!spellLights().removeIf(effect -> id.equals(effect.id()))) return;
      disableUndo();
      write(() -> spellLight.remove(table.campaign(), id));
      lightingChanged();
    }

    private void lightingChanged() {
      sight = null;
      write(() -> scenes.bumpActiveLightVersion(table.campaign()));
    }

    private void itemLightMoved(Item item) {
      if (!mappedLightSourcesEnabled()) return;
      boolean spell = spellLights().stream().anyMatch(effect -> item.id().equals(effect.itemId()));
      if (spell || ItemLighting.emitting(this, item)) lightingChanged();
      if (spell) SpellLighting.checkOverlap(this, null);
    }

    boolean automaticSight() {
      return geometry == EncounterGeometry.MAPPED
          && mappedLighting
          && "AUTOMATIC".equals(setting("lightingMode", String.class));
    }

    MappedSight sight() {
      if (sight == null || sightSeconds != seconds) {
        var active = scenes.currentScene(table.campaign(), false).orElse(null);
        sightSeconds = seconds;
        sight =
            new MappedSight(
                this,
                active == null ? null : active.id(),
                active == null ? null : active.lighting(),
                active == null ? Map.of() : scenes.lightOverrides(active.id()));
      }
      return sight;
    }

    private final Map<UUID, Map<UUID, Affliction>> pendingAfflictions = new HashMap<>();
    private final Map<UUID, Map<Integer, Integer>> pendingSlots = new HashMap<>();
    private final Map<UUID, SpellPayment> baseSpellPayments = new LinkedHashMap<>();
    private final Map<UUID, SpellPayment> paidSpells = new LinkedHashMap<>();
    private final Map<UUID, List<Item>> materialBefore = new LinkedHashMap<>();
    private final Map<UUID, Vitals> focusBefore = new LinkedHashMap<>();
    private final Map<UUID, List<ConditionInstance>> focusPaid = new LinkedHashMap<>();
    private final Map<UUID, List<Item>> pendingInventory = new LinkedHashMap<>();
    private final Map<UUID, Entry> storedEntries = new HashMap<>();
    private com.github.sbadolankaur.rpg.engine.combat.TurnBudget spellTurnBefore;
    private com.github.sbadolankaur.rpg.engine.combat.TurnBudget paidSpellTurn;
    private final Map<UUID, Map<String, Integer>> pendingResources = new HashMap<>();
    private final List<Runnable> writes = new ArrayList<>();
    private boolean stage;
    private boolean resuming;
    boolean scene;
    private ReactionReplay replay;
    private RandomSource resolutionRandom = random;
    private final Map<String, Object> settingsRead = new LinkedHashMap<>();
    private final List<PendingEvent> events = new ArrayList<>();
    private final List<Delta> clockChanges = new ArrayList<>();
    final List<UUID> groundedItems = new ArrayList<>();
    private final List<Warning> criticalWarnings = new ArrayList<>();
    final Set<UUID> concentrationFailed = new HashSet<>();
    private final List<JsonNode> rolls = new ArrayList<>();
    private final Map<String, Object> result = new LinkedHashMap<>();

    Context(
        Table table,
        UUID actor,
        long seconds,
        long clockVersion,
        SettingsView effective,
        ContentSet content,
        List<Entry> entries) {
      this.table = table;
      this.geometry = table.mapId() == null ? EncounterGeometry.UNMAPPED : EncounterGeometry.MAPPED;
      this.actor = actor;
      this.commandActor = actor;
      this.seconds = seconds;
      this.clockVersion = clockVersion;
      this.effective = effective;
      this.content = content;
      entries.forEach(
          entry -> {
            this.entries.put(entry.id(), entry);
            storedEntries.put(entry.id(), entry);
          });
    }

    RandomSource random() {
      return replay == null ? resolutionRandom : replay.random();
    }

    UUID spellEffectSource() {
      return spellEffectSource == null ? rootActionId : spellEffectSource;
    }

    java.util.Optional<JsonNode> spellRoll(UUID rollId, UUID targetId) {
      if (rollId == null) throw CombatSpellcasting.invalid("rollId", "INCORRECT");
      if (targetId == null) throw CombatSpellcasting.invalid("targetId", "INCORRECT");
      return store.unusedSpellRoll(table.id(), rollId, targetId);
    }

    ReactionReplay reactions() {
      return replay;
    }

    void preflight(List<String> keys) {
      if (!resuming && (replay == null || replay.canAskSettings()))
        settings.requireDecisions(table.campaign(), actor, keys, rootActionId);
    }

    private void write(Runnable operation) {
      if (stage) writes.add(operation);
      else operation.run();
    }

    private void flush() {
      writes.forEach(Runnable::run);
      writes.clear();
      pendingVitals.clear();
      pendingFalls = null;
      pendingAfflictions.clear();
      pendingSlots.clear();
      baseSpellPayments.clear();
      materialBefore.clear();
      focusBefore.clear();
      pendingInventory.clear();
      pendingResources.clear();
      profiles.clear();
      stage = false;
    }

    <T> T setting(String key, Class<T> type) {
      Object value = effective.value(key);
      settingsRead.put(key, value);
      return type.cast(value);
    }

    Creature creature(UUID id) {
      Entry entry = entries.get(id);
      if (entry == null) throw new CampaignException(Code.NOT_FOUND);
      var profile =
          profiles.computeIfAbsent(
              id, key -> roster.load(table.campaign(), actor, entry, content, effective));
      if (!stage) return profile;
      var base = profile.vitals();
      if (entry.character() != null && focusBefore.containsKey(id)) base = focusBefore.get(id);
      var vitals =
          entry.character() == null ? entry.npcVitals() : pendingVitals.getOrDefault(id, base);
      return profile.withState(
          entry, vitals, pendingResources.getOrDefault(id, profile.resources()));
    }

    com.github.sbadolankaur.rpg.engine.vision.Obscurement sightObscurement(
        UUID viewer, UUID target) {
      return automaticSight()
          ? sight().obscurement(creature(viewer), creature(target))
          : obscurement(target);
    }

    com.github.sbadolankaur.rpg.engine.vision.Obscurement obscurement(UUID combatant) {
      var entry = entries.get(combatant);
      var level = entry.lightOverride();
      if (level == null) {
        var active = scenes.currentScene(table.campaign(), false).orElse(null);
        if (active == null) level = com.github.sbadolankaur.rpg.engine.light.LightLevel.BRIGHT;
        else {
          var override =
              entry.character() == null
                  ? null
                  : scenes.lightOverrides(active.id()).get(entry.character());
          level =
              override == null
                  ? active.lighting().ambient()
                  : override.override(active.sunlit()).level();
        }
      }
      return switch (level) {
        case BRIGHT -> com.github.sbadolankaur.rpg.engine.vision.Obscurement.NONE;
        case DIM -> com.github.sbadolankaur.rpg.engine.vision.Obscurement.LIGHT;
        case DARKNESS -> com.github.sbadolankaur.rpg.engine.vision.Obscurement.HEAVY;
      };
    }

    String creatureType(Creature creature) {
      String monster = creature.entry().monster();
      return monster == null
          ? "humanoid"
          : String.valueOf(content.find("monster", monster).orElseThrow().fields().get("type"));
    }

    private Map<UUID, FallStore.Event> fallsInEncounter() {
      if (pendingFalls == null) {
        pendingFalls = new LinkedHashMap<>();
        for (var event : falls.active(table.id())) pendingFalls.put(event.fall().creature(), event);
      }
      return pendingFalls;
    }

    FallStore.Event activeFall(UUID creature) {
      var event = fallsInEncounter().get(creature);
      return event == null || event.fall().state().isFinal() ? null : event;
    }

    void stageFall(FallStore.Event event) {
      disableUndo();
      fallsInEncounter().put(event.fall().creature(), event);
    }

    void saveFall(FallStore.Event event) {
      stageFall(event);
      write(() -> falls.save(table.id(), event));
    }

    private UUID hazardScene() {
      return scene
          ? table.id()
          : scenes
              .currentScene(table.campaign(), false)
              .map(location -> location.id())
              .orElse(null);
    }

    Map<UUID, HazardStore.MapPlacement> mappedHazards() {
      if (mappedHazards == null) {
        UUID sceneId = hazardScene();
        mappedHazards =
            sceneId == null ? Map.of() : hazards.placementsForScene(table.campaign(), sceneId);
      }
      return mappedHazards;
    }

    Map<UUID, HazardStore.Trap> traps() {
      if (traps == null) {
        traps = new LinkedHashMap<>();
        UUID sceneId = hazardScene();
        for (var trap : hazards.traps(table.campaign(), sceneId, scene ? null : table.id()))
          traps.put(trap.id(), trap);
      }
      return traps;
    }

    void saveTrap(HazardStore.Trap trap) {
      disableUndo();
      traps().put(trap.id(), trap);
      write(() -> hazards.saveTrap(trap));
    }

    boolean isScene() {
      return scene;
    }

    HazardInstance activeHazard(UUID id) {
      var changed = pendingHazards.get(id);
      if (changed != null) return changed;
      var hazard =
          scene
              ? hazards.find(table.campaign(), table.id(), id)
              : hazards.active(table.campaign(), id);
      return hazard.orElseThrow(() -> CombatSpellcasting.invalid("hazardId", "INCORRECT"));
    }

    void changeHazard(HazardInstance before, HazardInstance after) {
      disableUndo();
      pendingHazards.put(after.id(), after);
      write(() -> hazards.update(before, after));
    }

    boolean hazardTriggered(UUID id, UUID event) {
      return hazards.triggered(id, event);
    }

    void hazardFired(HazardInstance before, HazardInstance after, UUID event) {
      disableUndo();
      pendingHazards.put(after.id(), after);
      write(() -> hazards.fire(before, after, event));
    }

    List<AfflictionStore.Active> expiringAfflictions() {
      var expiring = new ArrayList<AfflictionStore.Active>();
      for (UUID target : entries.keySet())
        for (var instance : afflictions(target).values())
          if (instance.live() && instance.endsAt() != null && instance.endsAt() <= seconds)
            expiring.add(new AfflictionStore.Active(target, instance));
      expiring.sort(
          java.util.Comparator.comparingLong(
                  (AfflictionStore.Active row) -> row.affliction().endsAt())
              .thenComparing(row -> row.affliction().id()));
      return expiring;
    }

    void activate(UUID target, Affliction candidate) {
      var instance = afflictions(target).get(candidate.id());
      if (instance == null || !instance.live()) return;
      if (instance.state() == Affliction.State.SUPPRESSED) {
        SpellAfflictions.reconcile(this, target);
        return;
      }
      Long deadline = instance.nextDeadline();
      if (deadline == null
          || deadline > seconds
          || instance.endsAt() != null && instance.endsAt() <= deadline) return;
      long end = seconds;
      UUID action = rootActionId;
      seconds = deadline;
      rootActionId =
          UUID.nameUUIDFromBytes(
              (instance.id() + "/" + deadline).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      try {
        if (!entries.get(target).present()
            || creature(target).vitals().health().state()
                == com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State.DEAD) {
          affliction(target, instance.ended(seconds, "TARGET_DEAD"));
        } else if (instance.kind() == Affliction.Kind.POISON) {
          if (instance.timing().applied()) CombatPoisons.repeatOnClock(this, target, instance);
          else CombatPoisons.activate(this, target, instance);
        } else if (instance.kind() == Affliction.Kind.DISEASE) {
          CombatDiseases.activate(this, target, instance);
        }
      } finally {
        seconds = end;
        rootActionId = action;
      }
    }

    private void activateDue() {
      record Due(Context owner, UUID target, Affliction instance, long deadline) {}
      var due = afflictions.activatingInCampaign(table.campaign(), seconds);
      var pending =
          new java.util.PriorityQueue<Due>(
              java.util.Comparator.comparingLong(Due::deadline)
                  .thenComparing(row -> row.instance().id()));
      Context outside = null;
      for (var row : due) {
        UUID target = row.target();
        if (row.encounter() == null && !scene) {
          target =
              entries.values().stream()
                  .filter(entry -> entry.present() && row.target().equals(entry.character()))
                  .map(Entry::id)
                  .findFirst()
                  .orElse(null);
        } else if (row.encounter() != null && !row.encounter().equals(table.id())) {
          continue;
        }
        if (target != null && entries.containsKey(target)) {
          pending.add(new Due(this, target, row.instance(), row.instance().nextDeadline()));
        } else if (row.encounter() == null) {
          if (outside == null) {
            outside = clockScene(table.campaign(), actor, seconds, effective, content, due);
            outside.stage = stage;
          }
          pending.add(
              new Due(outside, row.target(), row.instance(), row.instance().nextDeadline()));
        }
      }
      while (!pending.isEmpty()) {
        var work = pending.remove();
        var owner = work.owner();
        var current = owner.afflictions(work.target()).get(work.instance().id());
        if (current == null || !java.util.Objects.equals(current.nextDeadline(), work.deadline()))
          continue;
        disableUndo();
        int before = owner.events.size();
        owner.activate(work.target(), current);
        if (owner != this) events.addAll(owner.events.subList(before, owner.events.size()));
        var next = owner.afflictions(work.target()).get(current.id());
        Long nextDeadline = next.nextDeadline();
        if (nextDeadline != null && nextDeadline > work.deadline() && nextDeadline <= seconds)
          pending.add(new Due(owner, work.target(), next, nextDeadline));
      }
      if (stage && outside != null) write(outside::flush);
    }

    void addAffliction(UUID target, String source, Affliction affliction) {
      var entry = entries.get(target);
      noteAffliction(target, affliction);
      write(() -> afflictions.insert(target, entry.character(), source, affliction));
    }

    List<EncounterStore.Event> lairEvents(int sinceRound) {
      return store.lairEvents(table.id(), sinceRound);
    }

    Creature acting(UUID id) {
      if (table.phase() != EncounterState.Phase.ACTIVE || id == null || !id.equals(table.acting()))
        throw new CampaignException(Code.NOT_YOUR_TURN);
      return creature(id);
    }

    Creature canAct(UUID id) {
      return canAct(id, false);
    }

    Creature canAct(UUID id, boolean turnedMayAct) {
      var creature = acting(id);
      if (creature.incapacitated()
          || creature.conditions().contains(SpellFocus.LETHARGY)
          || creature.entry().tactics().surprised()
          || !turnedMayAct && creature.conditions().contains("srd-5.1:turned"))
        throw new CampaignException(Code.NO_ACTIONS_LEFT);
      return creature;
    }

    private void remember(UUID id) {
      if (captureUndo && !originals.containsKey(id)) originals.put(id, snapshot(id));
    }

    EncounterUndo.Snapshot snapshot(UUID id) {
      if (!entries.containsKey(id)) return null;
      var creature = creature(id);
      return new EncounterUndo.Snapshot(
          creature.entry(),
          creature.name(),
          creature.owner(),
          creature.vitals(),
          creature.resources(),
          equipment(creature),
          spellSlots(creature),
          afflictions(id),
          inventory(creature));
    }

    void disableUndo() {
      captureUndo = false;
    }

    int lastDmEvent() {
      for (int i = events.size() - 1; i >= 0; i--) {
        if (events.get(i).audience().equals("DM")) return i;
      }
      return -1;
    }

    Encounters.Recap recap() {
      var fallen = new LinkedHashMap<UUID, String>();
      var resources = new java.util.TreeMap<String, Integer>();
      for (var preimage : store.committedPreimages(table.id())) {
        var action = json.treeToValue(preimage, EncounterUndo.class);
        for (var change : action.changes()) {
          var before = change.before();
          var after = change.after();
          if (before == null || after == null) continue;
          if (before.vitals().health().current() > 0 && after.vitals().health().current() == 0)
            fallen.put(change.id(), after.name());
          after
              .resources()
              .forEach(
                  (key, used) -> {
                    int spent = used - before.resources().getOrDefault(key, 0);
                    if (spent > 0) resources.merge(key, spent, Integer::sum);
                  });
        }
      }
      for (var id : entries.keySet()) {
        var creature = creature(id);
        if (creature.vitals().health().current() == 0) fallen.putIfAbsent(id, creature.name());
      }
      return new Encounters.Recap(table.round(), List.copyOf(fallen.values()), resources);
    }

    EncounterUndo undo(Table before, long elapsed) {
      boolean publicOutput = events.stream().anyMatch(event -> event.audience().equals("ALL"));
      return EncounterUndo.of(this, before, elapsed, originals, publicOutput, clockChanges);
    }

    void update(Entry entry) {
      remember(entry.id());
      var before = entries.put(entry.id(), entry);
      if (!stage) profiles.remove(entry.id());
      if (!scene) write(() -> store.update(entry));
      if (mappedLightSourcesEnabled()
          && before != null
          && entry.character() != null
          && (!java.util.Objects.equals(before.position(), entry.position())
              || before.present() != entry.present())
          && (before.position() != null || entry.position() != null)) {
        var carried = inventory(creature(entry.id()));
        var anchors =
            spellLights().stream()
                .map(SpellLightStore.Effect::itemId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        boolean spell = carried.stream().anyMatch(item -> anchors.contains(item.id()));
        if (spell || carried.stream().anyMatch(item -> ItemLighting.emitting(this, item)))
          lightingChanged();
        if (spell) SpellLighting.checkOverlap(this, null);
      }
    }

    void add(Entry entry) {
      remember(entry.id());
      entries.put(entry.id(), entry);
      UUID encounter = table.id();
      write(() -> store.add(encounter, entry));
    }

    void queueCreatures(
        String monster, int count, UUID controller, MonsterSpawns.Tie tie, String spell) {
      UUID campaign = table.campaign();
      UUID id = ServerIds.at(Instant.now());
      // One familiar at a time: a new cast replaces the one that is still waiting.
      if (tie.vanishes() && controller != null)
        write(() -> store.clearQueuedCreatures(campaign, controller, spell));
      write(
          () ->
              store.queueCreature(
                  campaign,
                  id,
                  monster,
                  count,
                  controller,
                  tie.vanishes(),
                  tie.controlUntil(),
                  spell));
      dm("CreatureQueued", Map.of("monsterKey", monster, "count", count, "spellKey", spell));
    }

    void requireActiveSession() {
      if (campaigns.requireDm(table.campaign(), actor).sessionState()
          != CampaignView.SessionState.ACTIVE) throw new CampaignException(Code.SESSION_NOT_ACTIVE);
    }

    void requireNoOtherRunningEncounter() {
      if (store.hasRunning(table.campaign(), table.id()))
        throw new CampaignException(Code.ENCOUNTER_ACTIVE);
    }

    /** Creatures that spells made outside an encounter join when the encounter starts. */
    void joinQueuedCreatures() {
      UUID campaign = table.campaign();
      var queued = store.queuedCreatures(campaign);
      if (queued.isEmpty()) return;
      for (var creature : queued)
        MonsterSpawns.spawn(
            this,
            creature.monster(),
            creature.count(),
            creature.controller(),
            new MonsterSpawns.Tie(creature.vanishes(), null, creature.controlUntil()),
            creature.id());
      write(() -> store.clearQueuedCreatures(campaign));
    }

    void remove(UUID id) {
      remember(id);
      entries.remove(id);
      profiles.remove(id);
      UUID encounter = table.id();
      write(() -> store.remove(encounter, id));
    }

    Vitals health(Creature current, CombatHealth next) {
      return health(current, next, current.vitals().exhaustion());
    }

    void exhaustion(Creature current, int level) {
      if (level < 0 || level > 6) throw invalid();
      // A creature immune to exhaustion gains no level of it (monster condition immunities).
      if (level > current.vitals().exhaustion()
          && current.immunities().contains("srd-5.1:exhaustion")) return;
      var old = current.vitals().health();
      int max =
          com.github.sbadolankaur.rpg.engine.spell.SpellHealth.maximum(
              current.baseMaximumHp(), level, current.vitals().effects());
      int hp = HitPointRules.afterMaximumChange(old.current(), old.maximum(), max);
      var next =
          Exhaustion.dead(level)
              ? new CombatHealth(0, max, old.temporary(), State.DEAD, 0, 3)
              : new CombatHealth(
                  hp, max, old.temporary(), old.state(), old.successes(), old.failures());
      health(current, next, level);
    }

    private Vitals health(Creature current, CombatHealth next, int exhaustion) {
      remember(current.entry().id());
      var before = current.vitals();
      var breath = entries.get(current.entry().id()).breath();
      next = CombatEnvironment.limitRecovery(breath, before.health(), next);
      if (!MonsterTraits.effects(this, current.entry(), "swarm").isEmpty()
          && (next.current() > before.health().current()
              || next.temporary() > before.health().temporary())) {
        // A swarm cannot regain hit points or gain temporary hit points (RS-MON-023).
        next =
            new CombatHealth(
                Math.min(next.current(), before.health().current()),
                next.maximum(),
                Math.min(next.temporary(), before.health().temporary()),
                next.current() > before.health().current() ? before.health().state() : next.state(),
                next.current() > before.health().current()
                    ? before.health().successes()
                    : next.successes(),
                next.current() > before.health().current()
                    ? before.health().failures()
                    : next.failures());
      }
      var conditions = new HashSet<>(before.conditions());
      Long recoveryAt = null;
      long recoveryOrder = 0;
      if (next.state() == State.STABLE) {
        recoveryAt = before.recoveryAt();
        recoveryOrder = before.recoveryOrder();
        if (recoveryAt == null) {
          var recoveryRoll = DiceExpression.parse("1d4").roll(random());
          dice("StableRecovery", current.entry().id(), recoveryRoll);
          recoveryAt = Math.addExact(seconds, 3600L * recoveryRoll.total());
          recoveryOrder = nextEffectCreationOrder();
        }
      }
      if (next.state() != State.ALIVE) {
        conditions.add(CombatConditions.UNCONSCIOUS);
        conditions.add(CombatConditions.PRONE);
        if (before.health().state() == State.ALIVE) write(() -> roster.dropHeld(current));
      } else if (before.health().state() != State.ALIVE) {
        conditions.remove(CombatConditions.UNCONSCIOUS);
      }
      var vitals =
          new Vitals(
              next,
              recoveryAt,
              conditions,
              before.effects(),
              exhaustion,
              before.inspiration(),
              recoveryOrder);
      vitals(current, vitals);
      if (next.state() == State.DEAD && before.health().state() != State.DEAD)
        dm("CreatureDied", Map.of("combatantId", current.entry().id()));
      return vitals;
    }

    UUID nextSpellInstance() {
      if (spellCasts++ == 0) return rootActionId;
      return UUID.nameUUIDFromBytes(
          (rootActionId + ":spell:" + spellCasts)
              .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    UUID nextDamageInstance() {
      return UUID.nameUUIDFromBytes(
          (rootActionId + ":damage:" + ++damageInstances)
              .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    Long timeOfDeath(UUID combatant) {
      return scene
          ? store.characterTimeOfDeath(table.campaign(), combatant)
          : store.timeOfDeath(table.id(), combatant);
    }

    long nextEffectCreationOrder() {
      return clocks.nextEffectCreationOrder();
    }

    void vitals(Creature current, Vitals next) {
      remember(current.entry().id());
      if (com.github.sbadolankaur.rpg.engine.spell.SpellHealth.maximumShift(
              current.vitals().effects())
          != com.github.sbadolankaur.rpg.engine.spell.SpellHealth.maximumShift(next.effects())) {
        var health =
            com.github.sbadolankaur.rpg.engine.spell.SpellHealth.adjust(
                next.health(),
                com.github.sbadolankaur.rpg.engine.spell.SpellHealth.maximum(
                    current.baseMaximumHp(), next.exhaustion(), next.effects()));
        health =
            CombatEnvironment.limitRecovery(
                entries.get(current.entry().id()).breath(), current.vitals().health(), health);
        var keys = new HashSet<>(next.conditions());
        if (health.current() > 0) keys.remove(CombatConditions.UNCONSCIOUS);
        next =
            new Vitals(
                health,
                next.recoveryAt(),
                keys,
                next.effects(),
                next.exhaustion(),
                next.inspiration(),
                next.recoveryOrder());
      }
      var saved = next;
      if (current.entry().character() == null) update(current.entry().vitals(next));
      else {
        if (stage) pendingVitals.put(current.entry().id(), next);
        else profiles.remove(current.entry().id());
        write(() -> roster.writePlayer(current, saved));
      }
    }

    void dm(String type, Map<String, ?> data) {
      dmAt(type, seconds, data);
    }

    void dmAt(String type, long at, Map<String, ?> data) {
      events.add(new PendingEvent(type, "DM", null, data, at, table.round()));
    }

    void tell(String type, UUID recipient, String line) {
      if (livePlayerView && "PlayerCorrection".equals(type)) {
        dm(type, Map.of("text", line));
        return;
      }
      events.add(
          new PendingEvent(
              type,
              recipient == null ? "ALL" : "PLAYERS",
              recipient,
              Map.of("text", line),
              seconds,
              table.round()));
    }

    void reveal(UUID decider, UUID recipient, ReactionReplay.Disclosure disclosure) {
      events.add(
          new PendingEvent(
              "ReactionRollRevealed",
              recipient == null ? "DM" : "PLAYERS",
              recipient,
              Map.of("deciderId", decider, "disclosure", disclosure),
              seconds,
              table.round()));
    }

    void result(String key, Object value) {
      result.put(key, value);
    }

    Map<UUID, String> equipment(Creature creature) {
      return roster.equipment(creature);
    }

    void restoreEquipment(Creature creature, Map<UUID, String> slots) {
      remember(creature.entry().id());
      write(() -> roster.restoreEquipment(creature, slots));
      profiles.remove(creature.entry().id());
    }

    Map<UUID, Affliction> afflictions(UUID combatant) {
      return pendingAfflictions.computeIfAbsent(
          combatant,
          id ->
              scene
                  ? afflictions.forCharacter(table.campaign(), id)
                  : afflictions.forCombatant(id));
    }

    private void noteAffliction(UUID combatant, Affliction instance) {
      var current = new HashMap<>(afflictions(combatant));
      current.put(instance.id(), instance);
      pendingAfflictions.put(combatant, Map.copyOf(current));
    }

    void affliction(UUID combatant, Affliction affliction) {
      remember(combatant);
      noteAffliction(combatant, affliction);
      if (scene)
        write(() -> afflictions.updateForCharacter(table.campaign(), combatant, affliction));
      else write(() -> afflictions.update(combatant, affliction));
    }

    List<com.github.sbadolankaur.rpg.character.persistence.SpellBooks.Selection> spells(
        Creature creature) {
      return roster.spells(creature);
    }

    boolean proficientArmor(Creature creature) {
      return roster.proficientArmor(table.campaign(), creature, content);
    }

    Map<Integer, Integer> spellSlots(Creature creature) {
      UUID id = creature.entry().id();
      var staged = pendingSlots.get(id);
      if (staged != null) return staged;
      var baseline = baseSpellPayments.get(id);
      return baseline == null ? roster.spentSlots(creature) : baseline.slots();
    }

    void paySpellAction(com.github.sbadolankaur.rpg.engine.combat.TurnBudget after) {
      if (spellTurnBefore == null) spellTurnBefore = table.budget();
      paidSpellTurn = after;
      table = table.position(table.phase(), table.round(), table.acting(), after);
    }

    void paySpell(Creature caster, int level, int count, EncounterState.Tactics tactics) {
      UUID id = caster.entry().id();
      baseSpellPayments.computeIfAbsent(
          id,
          ignored -> {
            var baseline = storedEntries.get(id).tactics();
            return new SpellPayment(
                roster.spentSlots(caster), baseline.spellTurn(), baseline.reactionAvailable());
          });
      if (level > 0) spellSlot(caster, level, count);
      update(entries.get(id).tactics(tactics));
      paidSpells.put(
          id,
          new SpellPayment(spellSlots(caster), tactics.spellTurn(), tactics.reactionAvailable()));
    }

    List<Item> inventory(Creature creature) {
      UUID id = creature.entry().id();
      var staged = pendingInventory.get(id);
      if (staged != null) return staged;
      var baseline = materialBefore.get(id);
      return baseline == null ? roster.inventory(creature) : baseline;
    }

    List<com.github.sbadolankaur.rpg.character.persistence.CharacterStore.GroundItem>
        mappedGroundItems() {
      return table.mapId() == null ? List.of() : roster.mappedGroundItems(table.id());
    }

    void moveItemOnMap(Creature creature, Item item, CombatActions.GroundAction action) {
      disableUndo();
      boolean moved =
          switch (action) {
            case DROP ->
                roster.dropOnMap(creature, item.id(), table.id(), creature.entry().position());
            case PICK_UP -> roster.pickUpFromMap(table.id(), item.id(), creature);
          };
      if (!moved) throw new CampaignException(Code.ENCOUNTER_VERSION_CONFLICT);
      itemLightMoved(item);
    }

    void changeGroundLight(
        com.github.sbadolankaur.rpg.character.persistence.CharacterStore.GroundItem ground,
        com.github.sbadolankaur.rpg.engine.equipment.ItemLight light) {
      disableUndo();
      UUID encounter = table.id();
      var item = ground.item();
      write(
          () -> {
            if (!roster.groundItemLight(encounter, item.id(), light))
              throw new CampaignException(Code.ENCOUNTER_VERSION_CONFLICT);
            if (item.quantity() > 1) {
              var remainder = lightStackRemainder(item);
              roster.groundItem(encounter, remainder.id(), remainder, ground.position());
            }
          });
      lightingChanged();
    }

    private Item lightStackRemainder(Item original) {
      UUID id =
          UUID.nameUUIDFromBytes(
              (table.id() + ":" + rootActionId + ":light-remainder:" + original.id())
                  .getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return original.splitRemainder(id);
    }

    void addLightStackRemainder(Creature creature, Item original) {
      UUID owner = creature.entry().id();
      var remainder = lightStackRemainder(original);
      var items = new ArrayList<>(inventory(creature));
      items.add(remainder);
      pendingInventory.put(owner, List.copyOf(items));
      write(() -> roster.saveInventoryItem(creature, remainder));
    }

    UUID groundItem(
        Creature creature,
        Item item,
        com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell square) {
      UUID encounter = table.id();
      UUID id =
          item.quantity() == 1
              ? item.id()
              : UUID.nameUUIDFromBytes(
                  (encounter + ":" + rootActionId + ":ground:" + groundedItems.size())
                      .getBytes(java.nio.charset.StandardCharsets.UTF_8));
      consumeMaterial(creature, item);
      groundedItems.add(id);
      write(() -> roster.groundItem(encounter, id, item.quantity(1), square));
      return id;
    }

    void corrodeGroundItem(UUID item, int corrosion) {
      UUID encounter = table.id();
      write(() -> roster.groundCorrosion(encounter, item, corrosion));
    }

    /**
     * A thrown item that a rust monster destroyed: it never lands, so undo has nothing to remove.
     */
    void destroyGroundItem(UUID item) {
      groundedItems.remove(item);
      removeGroundItem(item);
    }

    void removeGroundItem(UUID item) {
      if (mappedLightSourcesEnabled()
          && mappedGroundItems().stream()
              .anyMatch(
                  ground ->
                      ground.item().id().equals(item)
                          && ItemLighting.emitting(this, ground.item()))) lightingChanged();
      UUID encounter = table.id();
      write(
          () -> {
            if (!roster.removeGroundItem(encounter, item))
              throw new CampaignException(Code.ENCOUNTER_VERSION_CONFLICT);
          });
    }

    void requireCarryCapacity(Creature creature, Item item) {
      setting("encumbranceRule", String.class);
      roster.requireCarryCapacity(table.campaign(), actor, creature, item);
    }

    void consumeMaterial(Creature creature, Item item) {
      changeItem(creature, item, item.quantity(item.quantity() - 1));
    }

    void changeItem(Creature creature, Item item, Item next) {
      UUID id = creature.entry().id();
      remember(id);
      materialBefore.computeIfAbsent(id, ignored -> roster.inventory(creature));
      var remaining = new ArrayList<>(inventory(creature));
      remaining.replaceAll(entry -> entry.id().equals(item.id()) ? next : entry);
      remaining.removeIf(entry -> entry.quantity() == 0);
      pendingInventory.put(id, List.copyOf(remaining));
      if (mappedLightSourcesEnabled()
          && creature.entry().position() != null
          && (ItemLighting.emitting(this, item) || ItemLighting.emitting(this, next))
          && (!java.util.Objects.equals(item.light(), next.light())
              || item.lit() != next.lit()
              || next.quantity() == 0
              || !java.util.Objects.equals(item.container(), next.container()))) lightingChanged();
      write(
          () -> {
            if (next.quantity() == 0) roster.itemQuantity(creature, item, 0);
            else roster.saveInventoryItem(creature, next);
          });
    }

    void restoreInventory(Creature creature, List<Item> desired) {
      remember(creature.entry().id());
      var current = roster.inventory(creature);
      if (mappedLightSourcesEnabled()
          && creature.entry().position() != null
          && !current.stream()
              .filter(item -> ItemLighting.emitting(this, item))
              .toList()
              .equals(desired.stream().filter(item -> ItemLighting.emitting(this, item)).toList()))
        lightingChanged();
      reviseInventory(creature, current, desired);
    }

    private void reviseInventory(Creature creature, List<Item> previous, List<Item> desired) {
      var after =
          desired.stream().collect(java.util.stream.Collectors.toMap(Item::id, item -> item));
      var before =
          previous.stream().collect(java.util.stream.Collectors.toMap(Item::id, item -> item));
      for (var old : previous)
        if (!after.containsKey(old.id())) roster.itemQuantity(creature, old, 0);
      for (var item : desired)
        if (!item.equals(before.get(item.id()))) roster.saveInventoryItem(creature, item);
    }

    void endPreviousFocus(UUID caster) {
      var marker =
          creature(caster).vitals().effects().stream()
              .filter(ConditionInstance::concentrationRecord)
              .findFirst()
              .orElse(null);
      if (marker == null) return;
      var affected = new ArrayList<UUID>();
      for (var id : entries.keySet()) {
        var vitals = creature(id).vitals();
        if (vitals.effects().stream().anyMatch(effect -> marker.source().equals(effect.source()))) {
          affected.add(id);
          focusBefore.putIfAbsent(id, vitals);
        }
      }
      SpellFocus.end(this, caster, "NEW_SPELL");
      for (var id : affected) focusPaid.put(id, creature(id).vitals().effects());
    }

    private SpellPayments spellPayments() {
      return new SpellPayments(
          spellTurnBefore,
          Map.copyOf(baseSpellPayments),
          Map.copyOf(materialBefore),
          Map.copyOf(focusBefore));
    }

    private void restoreSpellPaymentsForReplay(SpellPayments previous) {
      if (previous == null) return;
      spellTurnBefore = previous.turnBefore();
      baseSpellPayments.putAll(previous.before());
      if (previous.materialBefore() != null) materialBefore.putAll(previous.materialBefore());
      if (previous.focusBefore() != null) {
        focusBefore.putAll(previous.focusBefore());
        focusBefore.forEach(
            (id, vitals) -> {
              var entry = entries.get(id);
              if (entry.character() == null) entries.put(id, entry.vitals(vitals));
            });
      }
      if (spellTurnBefore != null)
        table = table.position(table.phase(), table.round(), table.acting(), spellTurnBefore);
      previous
          .before()
          .forEach(
              (id, baseline) -> {
                var entry = entries.get(id);
                entries.put(
                    id,
                    entry.tactics(
                        entry
                            .tactics()
                            .spellPayment(baseline.history(), baseline.reactionAvailable())));
              });
    }

    private Table persistSpellPayments(Table original) {
      focusPaid.forEach(
          (id, effects) -> {
            var stored = storedEntries.get(id);
            if (stored.character() == null) {
              store.update(stored.vitals(focusPayment(stored.npcVitals(), effects)));
            } else {
              var before = roster.load(table.campaign(), actor, stored, content, effective);
              roster.writePlayer(before, focusPayment(before.vitals(), effects));
            }
          });
      pendingInventory.forEach(
          (id, next) -> {
            var caster = creature(id);
            reviseInventory(caster, roster.inventory(caster), next);
          });
      for (var entry : paidSpells.entrySet()) {
        UUID id = entry.getKey();
        var payment = entry.getValue();
        var creature = creature(id);
        var baseline = baseSpellPayments.get(id).slots();
        payment
            .slots()
            .forEach(
                (level, used) -> {
                  if (used != baseline.getOrDefault(level, 0)
                      && creature.entry().character() != null)
                    roster.spellSlot(creature, level, used);
                });
        var stored = storedEntries.get(id);
        if (stored.character() == null)
          for (var slot : payment.slots().entrySet())
            stored = MonsterSpellcasting.withSlot(stored, slot.getKey(), slot.getValue());
        if (!scene)
          store.update(
              stored.tactics(
                  stored.tactics().spellPayment(payment.history(), payment.reactionAvailable())));
      }
      return paidSpellTurn == null
          ? original
          : original.position(original.phase(), original.round(), original.acting(), paidSpellTurn);
    }

    private Vitals focusPayment(Vitals current, List<ConditionInstance> effects) {
      var updated = current.effects(effects);
      boolean lostHeroism =
          current.effects().stream()
                  .anyMatch(
                      effect ->
                          effect
                              .key()
                              .equals(
                                  com.github.sbadolankaur.rpg.engine.spell.SpellHealth
                                      .HEROISM_TEMP_HP))
              && effects.stream()
                  .noneMatch(
                      effect ->
                          effect
                              .key()
                              .equals(
                                  com.github.sbadolankaur.rpg.engine.spell.SpellHealth
                                      .HEROISM_TEMP_HP));
      if (!lostHeroism) return updated;
      return new Vitals(
          com.github.sbadolankaur.rpg.engine.spell.SpellHealth.clearTemporary(updated.health()),
          updated.recoveryAt(),
          updated.conditions(),
          updated.effects(),
          updated.exhaustion(),
          updated.inspiration(),
          updated.recoveryOrder());
    }

    void spellSlot(Creature creature, int level, int used) {
      UUID id = creature.entry().id();
      remember(id);
      if (stage) {
        var slots = new HashMap<>(spellSlots(creature));
        if (used == 0) slots.remove(level);
        else slots.put(level, used);
        pendingSlots.put(id, Map.copyOf(slots));
      }
      if (creature.entry().character() == null)
        update(MonsterSpellcasting.withSlot(entries.get(id), level, used));
      else write(() -> roster.spellSlot(creature, level, used));
    }

    boolean alwaysPass(Creature creature, String feature) {
      return roster.alwaysPassReaction(creature, feature);
    }

    boolean wearsMetalArmor(Creature creature) {
      return inventory(creature).stream()
          .filter(item -> "ARMOR".equals(item.slot()))
          .flatMap(item -> content.find("item", item.key()).stream())
          .map(
              item ->
                  com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object(
                      item.fields().get("armorData")))
          .anyMatch(armor -> Boolean.TRUE.equals(armor.get("metal")));
    }

    boolean inorganic(Creature creature) {
      String monster = creature.entry().monster();
      return monster != null
          && content
              .find("monster", monster)
              .map(definition -> Boolean.TRUE.equals(definition.fields().get("inorganic")))
              .orElse(false);
    }

    void recharge(Creature creature, Trigger trigger) {
      recharge(creature, trigger, seconds);
    }

    private void recharge(Creature creature, Trigger trigger, long at) {
      UUID id = creature.entry().id();
      roster
          .recharge(table.campaign(), actor, creature, content, effective, trigger, random())
          .forEach(
              (key, recharge) -> {
                if (recharge.amount() > 0)
                  resource(creature(id), key, creature.resources().get(key) - recharge.amount());
                dmAt(
                    "ResourceRecharged",
                    at,
                    Map.of(
                        "combatantId",
                        id,
                        "resource",
                        key,
                        "amount",
                        recharge.amount(),
                        "dice",
                        recharge.dice()));
              });
    }

    void recordClockEvents(List<Event> events) {
      for (var event : events) {
        var payload = new LinkedHashMap<>(event.data());
        if (event.character() != null) payload.put("characterId", event.character());
        dmAt(event.type(), event.seconds(), payload);
      }
    }

    void advanceSceneCast(long elapsed) {
      long previous = seconds;
      seconds = Math.addExact(seconds, elapsed);
      sweepRoundClock(previous);
      result("timeSpentSeconds", elapsed);
    }

    void sweepRoundClock(long previous) {
      if (previous == seconds) return;
      setting("startTimeOfDay", String.class);
      setting("dawnTime", String.class);
      var present = entries.values().stream().filter(Encounters::present).toList();
      var playerIds =
          present.stream()
              .map(Entry::character)
              .filter(java.util.Objects::nonNull)
              .collect(java.util.stream.Collectors.toSet());
      var sweep =
          timeEffects.outsideEncounter(
              table.campaign(),
              actor,
              playerIds,
              previous,
              seconds - previous,
              effective,
              content,
              random());
      clockChanges.addAll(sweep.deltas());
      write(() -> timeEffects.apply(table.campaign(), sweep.deltas(), false));
      recordClockEvents(
          sweep.events().stream().filter(event -> event.type().equals("ClockAdvanced")).toList());
      activateDue();
      CombatEnvironment.advanceBreath(this);
      var afflictionEvents = CombatAfflictions.expire(this);
      var timed = new ArrayList<>(CombatEffects.expireClock(this));
      timed.addAll(afflictionEvents);
      for (var event : sweep.events()) {
        if (event.type().equals("EffectExpired")
            || event.type().equals("StableRecovered")
            || event.type().equals("AfflictionEnded")) timed.add(event);
      }
      timed.sort(
          java.util.Comparator.comparingLong(Event::seconds)
              .thenComparingLong(Event::creationOrder));
      recordClockEvents(timed);
      for (var event : sweep.events()) {
        if (event.type().equals("ClockAdvanced")
            || event.type().equals("EffectExpired")
            || event.type().equals("StableRecovered")
            || event.type().equals("AfflictionEnded")) continue;
        recordClockEvents(List.of(event));
        if ("DawnReached".equals(event.type())) {
          for (var entry : present) {
            var creature = creature(entry.id());
            recharge(creature, Trigger.DAWN, event.seconds());
            for (var item : inventory(creature)) {
              if (item.charges() == null) continue;
              var definition = content.find("item", item.key()).orElseThrow();
              int restored =
                  com.github.sbadolankaur.rpg.engine.equipment.ItemRecharge.atDawn(
                      definition.fields(), item.charges(), random());
              if (restored == item.charges()) continue;
              changeItem(creature, item, item.charges(restored));
              dmAt(
                  "ItemChargesRestored",
                  event.seconds(),
                  Map.of(
                      "combatantId",
                      entry.id(),
                      "itemId",
                      item.id(),
                      "restored",
                      restored - item.charges(),
                      "remaining",
                      restored));
            }
          }
        }
      }
    }

    void restoreClockEffects(List<Delta> changes) {
      write(() -> timeEffects.apply(table.campaign(), changes, true));
    }

    void resource(Creature creature, String key, int used) {
      UUID id = creature.entry().id();
      remember(id);
      if (stage) {
        var next = new HashMap<>(creature.resources());
        next.put(key, used);
        pendingResources.put(id, Map.copyOf(next));
      } else profiles.remove(id);
      write(() -> roster.setResource(creature, key, used));
    }

    void dice(String purpose, UUID creature, RollResult roll) {
      dice(purpose, creature, roll, null);
    }

    void dice(
        String purpose,
        UUID creature,
        RollResult roll,
        com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Assessment cover) {
      dice(purpose, creature, roll, cover, Map.of());
    }

    void dice(
        String purpose,
        UUID creature,
        RollResult roll,
        com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Assessment cover,
        Map<String, com.github.sbadolankaur.rpg.engine.vision.SightState> sightRulings) {
      var data = json.<tools.jackson.databind.node.ObjectNode>valueToTree(roll);
      if (!sightRulings.isEmpty()) data.set("sightRulings", json.valueToTree(sightRulings));
      if (cover != null) {
        data.put("cover", cover.degree().name());
        data.put("coverSource", cover.source().name());
      }
      for (int i = 0; i < roll.terms().size(); i++) {
        var term = roll.terms().get(i);
        if (term.criticalNotApplied()) {
          ((tools.jackson.databind.node.ObjectNode) data.path("terms").get(i))
              .put("critical_not_applied", true);
          criticalWarnings.add(new Warning(term.label(), term.source()));
        }
      }
      dm("DiceRolled", Map.of("purpose", purpose, "combatantId", creature, "roll", data));
      rolls.add(data);
      result("rolls", rolls);
    }
  }

  private record PendingEvent(
      String type,
      String audience,
      UUID recipient,
      Map<String, ?> payload,
      long gameSeconds,
      int round) {
    boolean auditedDuringPause() {
      return type.equals("SpellCast")
          || type.equals("SpellMaterialConsumed")
          || type.equals("ItemChargeSpent")
          || type.equals("DiceRolled")
          || type.equals("ReactionRollRevealed")
          || type.equals("CounterspellAlert")
          || type.equals("ConcentrationEnded") && "NEW_SPELL".equals(payload.get("reason"));
    }
  }

  private record Warning(String label, String source) {}
}
