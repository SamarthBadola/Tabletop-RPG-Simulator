package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.persistence.CommandStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.platform.InstanceMac;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CampaignCommands {
  private final Campaigns campaigns;
  private final CommandStore store;
  private final com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore checkpoints;
  private final InstanceMac mac;
  private final JsonMapper json;
  private final ReactionStore reactions;
  private final RestPlanningLifecycle restPlanning;
  private final EncounterNotifier notifier;

  public CampaignCommands(
      Campaigns campaigns,
      CommandStore store,
      com.github.sbadolankaur.rpg.campaign.persistence.CheckpointStore checkpoints,
      InstanceMac mac,
      JsonMapper json,
      ReactionStore reactions,
      RestPlanningLifecycle restPlanning,
      EncounterNotifier notifier) {
    this.campaigns = campaigns;
    this.store = store;
    this.checkpoints = checkpoints;
    this.mac = mac;
    this.json = json;
    this.reactions = reactions;
    this.restPlanning = restPlanning;
    this.notifier = notifier;
  }

  @Transactional(readOnly = true)
  public Clock readClock(UUID campaign, UUID actor) {
    campaigns.requireMember(campaign, actor);
    return store.clock(campaign, false);
  }

  public UUID newActionId() {
    return ServerIds.at(OffsetDateTime.now(ZoneOffset.UTC).toInstant());
  }

  @Transactional
  public Reply run(
      UUID campaign,
      UUID actor,
      Envelope envelope,
      Kind kind,
      Object body,
      Function<Clock, Change> mutation) {
    campaigns.requireDm(campaign, actor);
    return execute(campaign, actor, envelope, kind, body, mutation);
  }

  @Transactional
  public Reply runForMember(
      UUID campaign,
      UUID actor,
      Envelope envelope,
      Kind kind,
      Object body,
      Function<Clock, Change> mutation) {
    campaigns.requireMember(campaign, actor);
    return execute(campaign, actor, envelope, kind, body, mutation);
  }

  private Reply execute(
      UUID campaign,
      UUID actor,
      Envelope envelope,
      Kind kind,
      Object body,
      Function<Clock, Change> mutation) {
    Objects.requireNonNull(envelope.actionId());
    Clock clock = store.clock(campaign, true);
    byte[] hash = mac.sign("campaign-action:" + kind.name(), json.writeValueAsString(body));
    var previous = store.action(campaign, envelope.actionId());
    if (previous.isPresent()) {
      var action = previous.get();
      if (!actor.equals(action.actor()) || !MessageDigest.isEqual(hash, action.hash())) {
        throw new CampaignException(CampaignException.Code.IDEMPOTENCY_KEY_CONFLICT);
      }
      return new Reply(clock.version(), json.readTree(action.result()), true);
    }
    if (kind != Kind.REST_DECIDE
        && kind != Kind.SESSION_PAUSE
        && kind != Kind.SESSION_RESUME
        && kind != Kind.CHECKPOINT_SAVE
        && kind != Kind.CHECKPOINT_RESTORE) requireRestIdle(campaign);
    if ((kind == Kind.CLOCK_ADVANCE
            || kind == Kind.REST
            || kind == Kind.PREPARE_SPELLS
            || kind == Kind.RITUAL_CAST
            || kind == Kind.TIMED_SPELL_CAST
            || kind == Kind.SCENE_SPELL
            || kind == Kind.SCENE_ENVIRONMENT
            || kind == Kind.SCENE_ACTIVATE
            || kind == Kind.SCENE_EDIT
            || kind == Kind.SCENE_LIGHT_OVERRIDE
            || kind == Kind.MAP_SQUARES
            || kind == Kind.MAP_TRIGGER_ADD
            || kind == Kind.MAP_TRIGGER_REMOVE
            || kind == Kind.SESSION_END
            || kind == Kind.PACK_LIFECYCLE
            || kind == Kind.PACK_UPGRADE)
        && reactions.campaignHasWindow(campaign)) {
      throw new CampaignException(CampaignException.Code.REACTION_PENDING);
    }
    if (clock.version() != envelope.expectedVersion()) {
      throw new CampaignException(CampaignException.Code.CAMPAIGN_VERSION_CONFLICT);
    }
    Change change = mutation.apply(clock);
    if (kind == Kind.SESSION_END) closeRestPlanning(campaign);
    long next = Math.incrementExact(clock.version());
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    store.saveAction(
        campaign,
        envelope.actionId(),
        actor,
        hash,
        kind.name(),
        json.writeValueAsString(change.result()),
        json.writeValueAsString(change.settingsRead()),
        now);
    if (change.event() != null || !change.events().isEmpty()) {
      long sequence = Math.max(next, store.nextEventSequence(campaign));
      if (change.event() != null) {
        store.addEvent(
            campaign,
            sequence++,
            envelope.actionId(),
            change.event(),
            change.gameSeconds(),
            change.audience().name(),
            json.writeValueAsString(change.payload()),
            now);
      }
      for (var event : change.events()) {
        store.addEvent(
            campaign,
            sequence++,
            envelope.actionId(),
            event.type(),
            event.seconds(),
            event.audience().name(),
            json.writeValueAsString(event.payload()),
            now,
            event.recipient());
      }
    }
    store.updateClock(campaign, clock.gameSeconds(), change.gameSeconds(), next);
    if (kind == Kind.SESSION_END)
      checkpoints.save(campaign, null, "session-end", null, change.gameSeconds());
    return new Reply(next, json.valueToTree(change.result()), false);
  }

  @Transactional(readOnly = true)
  public List<CommandStore.LogEntry> logPage(
      UUID campaign, UUID actor, long before, int limit, List<String> types) {
    campaigns.requireDm(campaign, actor);
    return store.logPage(campaign, before, limit + 1, String.join(",", types));
  }

  @Transactional(readOnly = true)
  public java.util.List<CommandStore.EventSummary> recentEvents(UUID campaign, UUID actor) {
    var member = campaigns.requireMember(campaign, actor);
    return store.recentEvents(campaign, actor, member.role() == CampaignView.Role.DM);
  }

  public void requireRestIdle(UUID campaign) {
    if (restPlanning.resolving(campaign))
      throw new CampaignException(CampaignException.Code.REST_PENDING);
  }

  public void closeRestPlanning(UUID campaign) {
    restPlanning
        .discardPlanning(campaign)
        .forEach(
            owner ->
                notifier.changed(
                    EncounterNotifier.Scope.CAMPAIGN, campaign, Audience.PLAYERS.name(), owner));
  }

  public enum Kind {
    SETUP,
    SESSION_START,
    SESSION_PAUSE,
    SESSION_RESUME,
    SESSION_END,
    CLOCK_ADVANCE,
    REST,
    REST_OPEN,
    REST_PLAN,
    REST_CANCEL,
    REST_DECIDE,
    PREPARE_SPELLS,
    RITUAL_CAST,
    TIMED_SPELL_CAST,
    INVITE_REVOKE,
    MAP_CREATE,
    MAP_SQUARES,
    SCENE_CREATE,
    SCENE_EDIT,
    SCENE_HAZARD_PLACE,
    SCENE_TRAP_END,
    SCENE_ENVIRONMENT,
    SCENE_LIGHT_OVERRIDE,
    SCENE_ACTIVATE,
    SCENE_TEST,
    SCENE_SPELL,
    SCENE_REACTION,
    SETTING_DECIDE,
    SETTING_RESET,
    SETTING_MODE,
    CHARACTER_ROLL,
    CHARACTER_CREATE,
    CHARACTER_EDIT,
    CHARACTER_LEVEL_GRANT,
    CHARACTER_LEVEL_UP,
    PACK_UPGRADE,
    ENCOUNTER_CREATE,
    AMMUNITION_RECOVERY,
    MONSTER_IMAGE_SET,
    MONSTER_IMAGE_REMOVE,
    PORTRAIT_SET,
    PORTRAIT_REMOVE,
    JOURNAL_CREATE,
    JOURNAL_EDIT,
    JOURNAL_CANDIDATE_DECIDE,
    REMINDER_CREATE,
    REMINDER_DECIDE,
    SOUND_UPLOAD,
    SOUND_REMOVE,
    SCENE_IMAGE_SET,
    HANDOUT_UPLOAD,
    CHECKPOINT_SAVE,
    CHECKPOINT_RESTORE,
    PACK_LIFECYCLE,
    MAP_TRIGGER_ADD,
    MAP_TRIGGER_REMOVE,
    HELD_DISCARD
  }

  public enum Audience {
    DM,
    ALL,
    PLAYERS
  }

  public record Clock(long gameSeconds, long version) {}

  public record Envelope(UUID actionId, long expectedVersion) {}

  public record Reply(long version, JsonNode data, boolean replay) {}

  public record Event(
      String type, long seconds, Audience audience, Object payload, UUID recipient) {
    public Event(String type, long seconds, Audience audience, Object payload) {
      this(type, seconds, audience, payload, null);
    }
  }

  public record Change(
      long gameSeconds,
      String event,
      Audience audience,
      Object payload,
      Object result,
      Map<String, Object> settingsRead,
      List<Event> events) {
    public Change(
        long gameSeconds,
        String event,
        Audience audience,
        Object payload,
        Object result,
        Map<String, Object> settingsRead) {
      this(gameSeconds, event, audience, payload, result, settingsRead, List.of());
    }

    public Change {
      settingsRead = Map.copyOf(settingsRead);
      events = List.copyOf(events);
    }

    public Change(
        long gameSeconds, String event, Audience audience, Object payload, Object result) {
      this(gameSeconds, event, audience, payload, result, Map.of());
    }

    public Change withSettingsRead(Map<String, Object> reads) {
      return new Change(gameSeconds, event, audience, payload, result, reads, events);
    }

    public static Change at(
        Clock clock, String event, Audience audience, Object payload, Object result) {
      return new Change(clock.gameSeconds(), event, audience, payload, result);
    }

    public static Change unchanged(Clock clock, Object result) {
      return at(clock, null, Audience.DM, Map.of(), result);
    }
  }
}
