package com.github.sbadolankaur.rpg.rest.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Event;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.CampaignTimeEffects;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.SessionState;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.ReminderPreview;
import com.github.sbadolankaur.rpg.campaign.persistence.CampaignStore;
import com.github.sbadolankaur.rpg.campaign.persistence.CommandStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.character.application.CharacterSheets.View;
import com.github.sbadolankaur.rpg.encounter.application.EncounterDice;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.encounter.persistence.AfflictionStore;
import com.github.sbadolankaur.rpg.encounter.persistence.AfflictionStore.Expiration;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.dice.RandomSource;
import com.github.sbadolankaur.rpg.engine.dice.ReplayingRandomSource;
import com.github.sbadolankaur.rpg.engine.dice.RollResult;
import com.github.sbadolankaur.rpg.engine.kernel.GameClock;
import com.github.sbadolankaur.rpg.engine.kernel.SettingsView;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Kind;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Participant;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Preview;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Request;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Resolution;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Settings;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import com.github.sbadolankaur.rpg.rest.persistence.RestDraftStore;
import com.github.sbadolankaur.rpg.rest.persistence.RestDraftStore.Execution;
import com.github.sbadolankaur.rpg.rest.persistence.RestDraftStore.Pending;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CampaignRests implements CampaignTimeEffects {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CampaignSettings settings;
  private final ReactionStore reactions;
  private final EncounterStore encounters;
  private final AfflictionStore afflictions;
  private final RestParty party;
  private final RestDraftStore drafts;
  private final ReminderPreview reminders;

  @org.springframework.beans.factory.annotation.Value("${features.player-live-view:false}")
  private boolean livePlayerView;

  private final CampaignStore members;
  private final CommandStore clocks;
  private final JdbcTemplate jdbc;
  private final JsonMapper json;
  private final EncounterNotifier notifier;
  private final EncounterDice random;
  private final com.github.sbadolankaur.rpg.encounter.application.EncounterCommands environment;

  CampaignRests(
      Campaigns campaigns,
      CampaignCommands commands,
      CampaignSettings settings,
      ReactionStore reactions,
      EncounterStore encounters,
      AfflictionStore afflictions,
      RestParty party,
      RestDraftStore drafts,
      ReminderPreview reminders,
      CampaignStore members,
      CommandStore clocks,
      JdbcTemplate jdbc,
      JsonMapper json,
      EncounterNotifier notifier,
      EncounterDice random,
      @org.springframework.context.annotation.Lazy
          com.github.sbadolankaur.rpg.encounter.application.EncounterCommands environment) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.settings = settings;
    this.reactions = reactions;
    this.encounters = encounters;
    this.afflictions = afflictions;
    this.party = party;
    this.drafts = drafts;
    this.reminders = reminders;
    this.members = members;
    this.clocks = clocks;
    this.jdbc = jdbc;
    this.json = json;
    this.notifier = notifier;
    this.random = random;
    this.environment = environment;
  }

  @Transactional(readOnly = true)
  public List<View> characters(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return party.sheets(campaign, actor);
  }

  @Transactional(readOnly = true)
  public int minimumMinutes(UUID campaign, UUID actor, Kind kind) {
    campaigns.requireDm(campaign, actor);
    var rules = restRules(settings.effective(campaign, actor));
    return kind == Kind.LONG ? rules.longMinutes() : rules.shortMinutes();
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public PreviewResult preview(UUID campaign, UUID actor, RestInput input) {
    campaigns.requireDm(campaign, actor);
    var clock = commands.readClock(campaign, actor);
    var prepared = prepare(campaign, actor, clock.gameSeconds(), input, null);
    return new PreviewResult(
        prepared.preview(),
        prepared.studyItems(),
        clock.version(),
        reminders.crossings(campaign, actor, clock.gameSeconds(), prepared.preview().end()));
  }

  public record PreviewResult(
      Preview preview,
      Map<UUID, StudyItem> studyItems,
      long version,
      List<ReminderPreview.Crossing> reminderCrossings) {}

  public record StudyItem(UUID item, String name, boolean reveals) {}

  public Reply submit(
      UUID campaign, UUID actor, Envelope envelope, RestInput input, boolean confirmWarnings) {
    return submit(campaign, actor, envelope, input, confirmWarnings, null);
  }

  public Reply submit(
      UUID campaign,
      UUID actor,
      Envelope envelope,
      RestInput input,
      boolean confirmWarnings,
      UUID restId) {
    var submission = new Submission(input, confirmWarnings);
    return commands.run(
        campaign,
        actor,
        envelope,
        CampaignCommands.Kind.REST,
        restId == null ? submission : new PlannedSubmission(restId, submission),
        clock -> {
          var reviewed = reviewedPlan(campaign, restId, input);
          var prepared =
              prepare(campaign, actor, clock.gameSeconds(), reviewed, envelope.actionId());
          if (restId != null
              && drafts.read(campaign).orElseThrow().benefit() != prepared.preview().benefit())
            throw new CampaignException(Code.CAMPAIGN_VERSION_CONFLICT);
          if (!confirmWarnings
              && (prepared.preview().requiresConfirmation()
                  || !reminders
                      .crossings(campaign, actor, clock.gameSeconds(), prepared.preview().end())
                      .isEmpty())) throw RestInput.invalid("confirmWarnings", "REQUIRED");
          if (!reviewed.oneByOne().isEmpty()) {
            return runLive(
                campaign,
                actor,
                clock,
                new Execution(
                    restId,
                    reviewed,
                    json.valueToTree(
                        new RestSnapshot(
                            prepared.party().stream()
                                .map(member -> member.withResources(List.of()))
                                .toList(),
                            prepared.rules(),
                            prepared.preview(),
                            prepared.reads(),
                            prepared.studyItems())),
                    List.of(),
                    Map.of(),
                    null));
          }
          return complete(campaign, actor, clock, reviewed, prepared, restId, random, null);
        });
  }

  private Change complete(
      UUID campaign,
      UUID actor,
      CampaignCommands.Clock clock,
      RestInput input,
      Prepared prepared,
      UUID restId,
      RandomSource draws,
      RestResolver.LiveChoice choice) {
    var timeline = resolveRest(campaign, actor, clock.gameSeconds(), prepared, draws, choice);
    var result = timeline.result();
    var onset = timeline.onset();
    var completed =
        prepared.preview().benefit() == Kind.LONG
            ? prepared.preview().participants().stream()
                .filter(row -> row.warnings().isEmpty())
                .map(RestResolver.PreviewRow::id)
                .toList()
            : List.<UUID>of();
    var progression =
        completed.isEmpty()
            ? List.<Event>of()
            : environment.diseasesAfterRest(
                campaign, actor, result.end(), completed, Set.copyOf(input.diseaseSaveIds()));
    var expiry = expireCampaign(campaign, result);
    result = expiry.result();
    var equipmentEvents =
        new ArrayList<>(
            party.rechargeItems(
                campaigns.contentFor(campaign, actor), prepared.party(), result.events(), draws));
    equipmentEvents.addAll(onset);
    equipmentEvents.addAll(progression);
    equipmentEvents.sort(java.util.Comparator.comparingLong(Event::seconds));
    var reportEvents = new ArrayList<>(result.events());
    long end = result.end();
    prepared
        .studyItems()
        .forEach(
            (character, study) -> {
              if (study.reveals()) {
                party.revealStudyItem(study.item());
                var data =
                    Map.<String, Object>of(
                        "itemId", study.item(), "characterId", character, "source", "STUDY");
                equipmentEvents.add(new Event("ItemIdentified", end, Audience.DM, data));
                reportEvents.add(new RestResolver.Event("ItemIdentified", end, character, data));
              }
            });
    var report =
        Map.of(
            "gameTimeSeconds", result.end(),
            "timeOfDaySeconds",
                GameClock.timeOfDay(result.end(), prepared.rules().startTimeOfDay()),
            "events", reportEvents,
            "interruptionOutcome", prepared.preview().interruptionOutcome());
    if (livePlayerView) savePlayerResults(campaign, input, result);
    if (restId != null) {
      var draft = drafts.read(campaign).orElseThrow();
      drafts.complete(campaign);
      draft.owners().forEach(owner -> signal(campaign, owner));
    }
    return change(result, report, prepared.reads(), expiry.npcIds(), equipmentEvents);
  }

  private void savePlayerResults(UUID campaign, RestInput input, Resolution result) {
    for (var participant : result.participants()) {
      UUID character = participant.id();
      if (!input.participantIds().contains(character)) continue;
      var ownEvents =
          result.events().stream().filter(e -> character.equals(e.character())).toList();
      var rolls =
          ownEvents.stream()
              .filter(e -> e.type().equals("HitDieSpent") || e.type().equals("SongOfRestRolled"))
              .map(e -> e.data().get("roll"))
              .filter(RollResult.class::isInstance)
              .map(RollResult.class::cast)
              .toList();
      int healed =
          ownEvents.stream()
              .filter(e -> e.type().equals("HpRegained"))
              .mapToInt(e -> (int) e.data().get("amount"))
              .sum();
      int diceLeft =
          participant.hitDice().values().stream().mapToInt(Integer::intValue).sum()
              - participant.spentHitDice().values().stream().mapToInt(Integer::intValue).sum();
      drafts.saveResult(
          campaign,
          new com.github.sbadolankaur.rpg.campaign.application.PlayerRestView.Result(
              character,
              participant.health().current(),
              participant.health().maximum(),
              healed,
              diceLeft,
              rolls));
    }
  }

  private RestInput reviewedPlan(UUID campaign, UUID restId, RestInput requested) {
    var draft = drafts.read(campaign).orElse(null);
    if (draft == null && restId == null) {
      if (!requested.oneByOne().isEmpty()) throw RestInput.invalid("oneByOne", "INCORRECT");
      return requested;
    }
    if (draft == null || !draft.id().equals(restId))
      throw new CampaignException(Code.REST_NOT_ALLOWED);
    if (!draft.invites().keySet().containsAll(requested.oneByOne().keySet()))
      throw RestInput.invalid("oneByOne", "INCORRECT");
    var invitation = draft.input();
    if (requested.kind() != invitation.kind()
        || requested.durationMinutes() != invitation.durationMinutes()
        || requested.interrupted() != invitation.interrupted()
        || !requested.participantIds().equals(invitation.participantIds())) {
      throw new CampaignException(Code.REST_NOT_ALLOWED);
    }
    var reviewed = requested;
    for (var entry : draft.invites().entrySet()) {
      UUID character = entry.getKey();
      var player = entry.getValue();
      var submitted = new RestInput.PlayerPlan(requested, character);
      if (!drafts.stillOwnedBy(campaign, character, player.owner()))
        throw new CampaignException(Code.CAMPAIGN_VERSION_CONFLICT);
      if (player.plan() == null) {
        boolean explicitLongPlan =
            requested.kind() == Kind.LONG && requested.ateAndDrank().containsKey(character);
        if (submitted.empty() && !explicitLongPlan)
          throw new CampaignException(Code.REST_NOT_ALLOWED);
      } else {
        if (!submitted.empty() && !submitted.equals(player.plan()))
          throw new CampaignException(Code.CAMPAIGN_VERSION_CONFLICT);
        reviewed = reviewed.withPlan(character, player.plan());
      }
    }
    if (reviewed.oneByOne().keySet().stream()
        .anyMatch(
            character ->
                draft.invites().get(character).plan() == null
                    || !draft.invites().get(character).plan().oneByOne()))
      throw RestInput.invalid("oneByOne", "INCORRECT");
    return reviewed;
  }

  @Transactional
  public Reply decide(UUID campaign, UUID actor, Envelope key, RestDecision decision) {
    var membership = campaigns.requireMember(campaign, actor);
    clocks.clock(campaign, true);
    boolean dm = membership.role() == Role.DM;
    if (dm && (decision.roll() || !decision.confirm())
        || !dm
            && (decision.confirm() || !drafts.stillOwnedBy(campaign, decision.character(), actor)))
      throw new CampaignException(Code.FORBIDDEN);
    return commands.runForMember(
        campaign,
        actor,
        key,
        CampaignCommands.Kind.REST_DECIDE,
        decision,
        clock -> {
          var execution =
              drafts
                  .execution(campaign)
                  .filter(current -> current.restId().equals(decision.restId()))
                  .orElseThrow(() -> new CampaignException(Code.REST_NOT_ALLOWED));
          var pending = execution.pending();
          if (!decision.id().equals(pending.id())
              || !decision.character().equals(pending.roll().character()))
            throw new CampaignException(Code.CAMPAIGN_VERSION_CONFLICT);
          if (!dm
              && !actor.equals(
                  drafts.read(campaign).orElseThrow().invites().get(decision.character()).owner()))
            throw new CampaignException(Code.FORBIDDEN);
          if (membership.sessionState() != SessionState.ACTIVE && !dm)
            throw new CampaignException(Code.SESSION_NOT_ACTIVE);
          var choices = new java.util.TreeMap<>(execution.choices());
          var answers = new ArrayList<>(choices.getOrDefault(decision.character(), List.of()));
          answers.add(decision.roll());
          choices.put(decision.character(), List.copyOf(answers));
          UUID operator =
              dm
                  ? actor
                  : members
                      .dungeonMaster(campaign)
                      .orElseThrow(() -> new CampaignException(Code.FORBIDDEN));
          return runLive(
              campaign,
              operator,
              clock,
              new Execution(
                  execution.restId(),
                  execution.input(),
                  execution.prepared(),
                  execution.draws(),
                  choices,
                  pending));
        });
  }

  private Change runLive(
      UUID campaign, UUID dm, CampaignCommands.Clock clock, Execution execution) {
    var draws = new ReplayingRandomSource(execution.draws(), random);
    var snapshot = json.treeToValue(execution.prepared(), RestSnapshot.class);
    // The installed definitions supply the executable recharge rules for the pinned party.
    var resources =
        participants(campaign, dm).stream()
            .collect(java.util.stream.Collectors.toMap(Participant::id, Participant::resources));
    var frozenParty =
        snapshot.party().stream()
            .map(
                member ->
                    member.withResources(
                        java.util.Objects.requireNonNull(resources.get(member.id()))))
            .toList();
    var prepared =
        new Prepared(
            execution.input().toRequest(true),
            frozenParty,
            snapshot.rules(),
            snapshot.preview(),
            snapshot.reads(),
            snapshot.studyItems());
    return jdbc.execute(
        (ConnectionCallback<Change>)
            connection -> {
              // Clock effects can touch storage before the first Hit Die. Restore that work when
              // play pauses.
              var savepoint = connection.setSavepoint();
              try {
                var result =
                    complete(
                        campaign,
                        dm,
                        clock,
                        execution.input(),
                        prepared,
                        execution.restId(),
                        draws,
                        roll -> {
                          var previous =
                              execution.choices().getOrDefault(roll.character(), List.of());
                          int index = roll.diceSpent() - 1;
                          if (index < previous.size()) return previous.get(index);
                          throw new WaitForRestChoice(roll);
                        });
                draws.draws();
                connection.releaseSavepoint(savepoint);
                return result;
              } catch (WaitForRestChoice waiting) {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
                var pending = new Pending(commands.newActionId(), waiting.roll);
                drafts.saveExecution(
                    campaign,
                    new Execution(
                        execution.restId(),
                        execution.input(),
                        execution.prepared(),
                        draws.draws(),
                        execution.choices(),
                        pending));
                var draft = drafts.read(campaign).orElseThrow();
                signal(campaign, draft.invites().get(pending.roll().character()).owner());
                if (execution.pending() != null
                    && !execution.pending().roll().character().equals(pending.roll().character())) {
                  signal(
                      campaign,
                      draft.invites().get(execution.pending().roll().character()).owner());
                }
                return Change.unchanged(
                    clock, Map.of("pending", true, "restId", execution.restId()));
              }
            });
  }

  private void signal(UUID campaign, UUID owner) {
    notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, Audience.PLAYERS.name(), owner);
  }

  public record RestDecision(UUID restId, UUID character, UUID id, boolean roll, boolean confirm) {}

  private static final class WaitForRestChoice extends RuntimeException {
    private final RestResolver.LiveRoll roll;

    WaitForRestChoice(RestResolver.LiveRoll roll) {
      super(null, null, false, false);
      this.roll = roll;
    }
  }

  private record PlannedSubmission(UUID restId, Submission submission) {}

  private record RestTimeline(Resolution result, List<Event> onset) {}

  private RestTimeline resolveRest(
      UUID campaign,
      UUID actor,
      long start,
      Prepared prepared,
      RandomSource draws,
      RestResolver.LiveChoice choice) {
    long end = prepared.preview().end();
    if (afflictions.activatingInCampaign(campaign, end).isEmpty()) {
      var result =
          RestResolver.finish(
              start,
              prepared.request(),
              prepared.preview(),
              RestResolver.advance(start, end - start, prepared.party(), prepared.rules(), draws),
              prepared.rules(),
              draws,
              choice);
      party.save(prepared.party(), result.participants());
      return new RestTimeline(result, List.of());
    }
    var clockEvents = new ArrayList<>(clockHeader(start, end, prepared.rules()));
    var onset = new ArrayList<Event>();
    var states = prepared.party();
    long now = start;
    do {
      long deadline = nextAfflictionDeadline(campaign, now, end);
      var pulse = RestResolver.advance(now, deadline - now, states, prepared.rules(), draws);
      party.save(states, pulse.participants());
      var expiry = expireCampaign(campaign, pulse).result();
      expiry.events().stream()
          .filter(event -> !event.type().equals("ClockAdvanced"))
          .forEach(clockEvents::add);
      onset.addAll(environment.activateAfflictions(campaign, actor, deadline, draws));
      states = participants(campaign, actor);
      now = deadline;
    } while (now < end);
    var rest =
        RestResolver.finish(
            start,
            prepared.request(),
            prepared.preview(),
            new Resolution(end, states, clockEvents),
            prepared.rules(),
            draws,
            choice);
    party.save(states, rest.participants());
    return new RestTimeline(rest, onset);
  }

  public record DiseaseChoice(UUID id, String name, int dc) {}

  @Transactional(readOnly = true)
  public Map<UUID, List<DiseaseChoice>> diseaseChoices(
      UUID campaign, UUID actor, List<View> candidates, long end) {
    campaigns.requireDm(campaign, actor);
    var result = new LinkedHashMap<UUID, List<DiseaseChoice>>();
    for (var candidate : candidates)
      result.put(candidate.id(), diseaseChoices(campaign, actor, candidate.id(), end));
    return Map.copyOf(result);
  }

  private List<DiseaseChoice> diseaseChoices(UUID campaign, UUID actor, UUID character, long end) {
    var content = campaigns.contentFor(campaign, actor);
    return afflictions.forCharacter(campaign, character).values().stream()
        .filter(
            instance ->
                instance.state()
                        == com.github.sbadolankaur.rpg.engine.affliction.Affliction.State.ACTIVE
                    && instance.timing().currentDc() != null
                    && (instance.endsAt() == null || instance.endsAt() > end)
                    && (instance.timing().applied() || instance.timing().due(end)))
        .map(
            instance ->
                new DiseaseChoice(
                    instance.id(),
                    content.find("affliction", instance.definitionKey()).orElseThrow().name(),
                    instance.timing().currentDc()))
        .sorted(
            java.util.Comparator.comparing(DiseaseChoice::name).thenComparing(DiseaseChoice::id))
        .toList();
  }

  private Prepared prepare(UUID campaign, UUID actor, long start, RestInput input, UUID actionId) {
    if (reactions.campaignHasWindow(campaign)) throw new CampaignException(Code.REACTION_PENDING);
    if (encounters.hasRunning(campaign)) throw new CampaignException(Code.ENCOUNTER_ACTIVE);
    if (campaigns.requireDm(campaign, actor).sessionState() != SessionState.ACTIVE)
      throw new CampaignException(Code.SESSION_NOT_ACTIVE);
    if (input.durationMinutes() < 1
        || input.durationMinutes() > GameClock.MAX_ADVANCE / 60
        || start > Long.MAX_VALUE - input.durationMinutes() * 60L)
      throw RestInput.invalid("durationMinutes", "OUT_OF_RANGE");

    var effective = settings.effective(campaign, actor);
    var rules = restRules(effective);
    boolean interruptedLong =
        input.interrupted() && input.kind() == Kind.LONG && input.durationMinutes() >= 60;
    boolean shortBenefit =
        input.kind() == Kind.SHORT && !input.interrupted()
            || interruptedLong && rules.interruptedLongRest();
    var request = input.toRequest(input.kind() == Kind.SHORT || interruptedLong);
    var participants = participants(campaign, actor);
    Preview preview;
    try {
      preview = RestResolver.preview(start, request, participants, rules);
    } catch (RestResolver.Rejected failure) {
      if (failure.field() != null) throw RestInput.invalid(failure.field(), failure.fieldCode());
      Code code =
          switch (failure.problem()) {
            case NOT_FOUND -> Code.NOT_FOUND;
            case REST_NOT_ALLOWED -> Code.REST_NOT_ALLOWED;
            case REST_TOO_SHORT -> Code.REST_TOO_SHORT;
            case HIT_DICE_UNAVAILABLE -> Code.HIT_DICE_UNAVAILABLE;
            case INVALID_CHOICES -> Code.VALIDATION_FAILED;
          };
      throw new CampaignException(code, Map.of("participantIds", failure.participants()));
    }
    var reads = new ArrayList<>(List.of("restVariant", "startTimeOfDay", "dawnTime"));
    if ("CUSTOM".equals(effective.value("restVariant")))
      reads.addAll(List.of("shortRestMinutes", "longRestMinutes", "longRestIntervalHours"));
    if (interruptedLong) reads.add("interruptedLongRestGivesShortRest");
    if (shortBenefit
        && request.plans().stream()
            .anyMatch(
                plan ->
                    plan.spendUntil() != null
                        || plan.oneByOne()
                        || plan.spendCount() != null && plan.spendCount() > 0))
      reads.add("hitDiceMethod");
    if (actionId != null) settings.requireDecisions(campaign, actor, reads, actionId);
    var studies = new LinkedHashMap<UUID, StudyItem>();
    if (!input.studyItemId().isEmpty()) {
      var content = campaigns.contentFor(campaign, actor);
      input
          .studyItemId()
          .forEach(
              (character, id) ->
                  studies.put(
                      character, party.studyItem(content, character, id, !input.interrupted())));
    }
    if (!input.diseaseSaveIds().isEmpty()) {
      var eligible =
          preview.participants().stream()
              .filter(row -> row.warnings().isEmpty())
              .flatMap(row -> diseaseChoices(campaign, actor, row.id(), preview.end()).stream())
              .map(DiseaseChoice::id)
              .collect(java.util.stream.Collectors.toSet());
      if (!eligible.containsAll(input.diseaseSaveIds()))
        throw RestInput.invalid("diseaseSaveIds", "INCORRECT");
    }
    return new Prepared(
        request,
        participants,
        rules,
        preview,
        readValues(effective, reads),
        java.util.Collections.unmodifiableMap(studies));
  }

  private long nextAfflictionDeadline(UUID campaign, long start, long end) {
    var due = afflictions.activatingInCampaign(campaign, end);
    return due.isEmpty() ? end : Math.max(start, due.getFirst().instance().nextDeadline());
  }

  @Override
  public Change advance(UUID campaign, UUID actor, long start, long seconds) {
    var effective = settings.effective(campaign, actor);
    var rules = restRules(effective);
    var content = campaigns.contentFor(campaign, actor);
    long end = Math.addExact(start, seconds);
    var timed = new ArrayList<RestResolver.Event>();
    var sent = new ArrayList<Event>();
    var npcIds = new java.util.HashSet<UUID>();
    long cursor = start;
    timed.addAll(clockHeader(start, end, rules));
    do {
      long deadline = nextAfflictionDeadline(campaign, cursor, end);
      var pulse = advancePulse(campaign, actor, cursor, deadline - cursor, rules, content);
      pulse.result().events().stream()
          .filter(event -> !event.type().equals("ClockAdvanced"))
          .forEach(timed::add);
      npcIds.addAll(pulse.npcIds());
      sent.addAll(pulse.events());
      cursor = deadline;
    } while (cursor < end);
    var report =
        Map.of(
            "gameTimeSeconds",
            end,
            "effectsEnded",
            timed.stream().filter(event -> event.type().equals("EffectExpired")).toList(),
            "timeOfDaySeconds",
            GameClock.timeOfDay(end, rules.startTimeOfDay()));
    return change(
        new Resolution(end, List.of(), timed),
        report,
        readValues(effective, List.of("startTimeOfDay", "dawnTime")),
        npcIds,
        sent);
  }

  private List<RestResolver.Event> clockHeader(long start, long end, Settings rules) {
    return RestResolver.advance(start, end - start, List.of(), rules, random).events().stream()
        .filter(event -> event.type().equals("ClockAdvanced"))
        .toList();
  }

  private record ClockPulse(Resolution result, Set<UUID> npcIds, List<Event> events) {}

  private ClockPulse advancePulse(
      UUID campaign, UUID actor, long start, long seconds, Settings rules, ContentSet content) {
    var characters = party.clockParticipants(campaign, actor, content);
    var combat =
        encounters.list(campaign).stream()
            .filter(table -> table.phase() == Phase.ACTIVE || table.phase() == Phase.INITIATIVE)
            .findFirst()
            .orElse(null);
    var npcs =
        combat == null
            ? List.<Entry>of()
            : encounters.entries(combat.id()).stream()
                .filter(entry -> entry.present() && entry.character() == null)
                .toList();
    var clockCreatures = new ArrayList<>(characters);
    npcs.stream().map(CampaignRests::npcTimers).forEach(clockCreatures::add);
    var result = RestResolver.advance(start, seconds, clockCreatures, rules, random);
    party.save(characters, result.participants().subList(0, characters.size()));
    boolean npcChanged = false;
    for (int i = 0; i < npcs.size(); i++) {
      var old = npcs.get(i);
      var next = result.participants().get(characters.size() + i);
      npcChanged |= saveNpcClockEffects(old, next);
    }
    var recharge = party.rechargeItems(content, characters, result.events(), random);
    var onset = environment.activateAfflictions(campaign, actor, result.end());
    var breath =
        combat == null
            ? List.<Event>of()
            : environment.advanceBreath(campaign, actor, combat.id(), result.end());
    var expiry = expireCampaign(campaign, result);
    result = expiry.result();
    var npcIds = new java.util.HashSet<>(expiry.npcIds());
    npcs.stream().map(Entry::id).forEach(npcIds::add);
    if (combat != null && !npcChanged)
      npcChanged = npcs.stream().anyMatch(entry -> expiry.npcIds().contains(entry.id()));
    if (npcChanged || !breath.isEmpty())
      encounters.update(combat, Math.incrementExact(combat.version()));
    var events = new ArrayList<>(recharge);
    events.addAll(onset);
    events.addAll(breath);
    return new ClockPulse(result, npcIds, events);
  }

  private static Participant npcTimers(Entry npc) {
    var vitals = npc.npcVitals();
    return new Participant(
        npc.id(),
        vitals.health(),
        vitals.health().maximum(),
        0,
        vitals.exhaustion(),
        null,
        vitals.recoveryAt(),
        Map.of(),
        Map.of(),
        Map.of(),
        List.of(),
        vitals.effects(),
        vitals.inspiration(),
        0,
        0,
        null,
        vitals.conditions(),
        vitals.recoveryOrder());
  }

  private boolean saveNpcClockEffects(Entry npc, Participant state) {
    var conditions = new java.util.HashSet<>(state.conditions());
    if (npc.npcVitals().health().current() == 0 && state.health().current() > 0)
      conditions.remove(CombatConditions.UNCONSCIOUS);
    var next =
        new Vitals(
            state.health(),
            state.recoveryAt(),
            conditions,
            state.effects(),
            state.exhaustion(),
            state.inspiration(),
            state.recoveryOrder());
    if (next.equals(npc.npcVitals())) return false;
    encounters.update(npc.vitals(next));
    return true;
  }

  @Override
  public Sweep outsideEncounter(
      UUID campaign,
      UUID actor,
      Set<UUID> roster,
      long start,
      long seconds,
      SettingsView pinned,
      ContentSet content,
      RandomSource dice) {
    var before = party.outsideEncounter(campaign, actor, roster, content, pinned);
    var result = RestResolver.advance(start, seconds, before, restRules(pinned), dice);
    var recharges = party.planCharges(content, before, result.events(), dice);
    var visible = before.stream().map(Participant::id).collect(java.util.stream.Collectors.toSet());
    var expiry =
        afflictions.expiringInCampaign(campaign, result.end()).stream()
            .filter(row -> row.character() && visible.contains(row.target()))
            .collect(java.util.stream.Collectors.groupingBy(Expiration::target));
    var deltas = new ArrayList<Delta>();
    for (int i = 0; i < before.size(); i++) {
      var old = RestParty.clockState(before.get(i));
      var next = RestParty.clockState(result.participants().get(i));
      UUID id = before.get(i).id();
      var charges =
          recharges.stream()
              .filter(change -> change.character().equals(id))
              .map(RestParty.Recharge::change)
              .toList();
      var ended =
          expiry.getOrDefault(id, List.of()).stream()
              .map(row -> new AfflictionChange(row.before(), row.ended()))
              .toList();
      if (!old.equals(next) || !charges.isEmpty() || !ended.isEmpty())
        deltas.add(new Delta(id, old, next, charges, ended));
    }
    var events = new ArrayList<com.github.sbadolankaur.rpg.engine.rest.RestResolver.Event>();
    var expirations =
        expiry.values().stream()
            .flatMap(List::stream)
            .sorted(java.util.Comparator.comparing(row -> row.before().id()))
            .map(Expiration::event)
            .toList();
    for (var event : interleaveExpiry(result.events(), expirations)) {
      events.add(event);
      if (event.type().equals("DawnReached"))
        recharges.stream()
            .filter(change -> change.seconds() == event.seconds())
            .map(RestParty.Recharge::event)
            .forEach(events::add);
    }
    return new Sweep(List.copyOf(deltas), List.copyOf(events));
  }

  @Override
  public void apply(UUID campaign, List<Delta> deltas, boolean undo) {
    for (var delta : deltas) {
      party.apply(delta, undo);
      for (var change : delta.afflictions()) {
        afflictions.updateForCharacter(
            campaign, delta.character(), undo ? change.before() : change.after());
      }
    }
  }

  private record CampaignExpiry(Resolution result, Set<UUID> npcIds) {}

  private CampaignExpiry expireCampaign(UUID campaign, Resolution resolution) {
    var due = afflictions.expiringInCampaign(campaign, resolution.end());
    var npcIds = new java.util.HashSet<UUID>();
    for (var row : due) {
      if (row.character()) afflictions.updateForCharacter(campaign, row.target(), row.ended());
      else {
        afflictions.update(row.target(), row.ended());
        npcIds.add(row.target());
      }
    }
    var expiry = due.stream().map(Expiration::event).toList();
    return new CampaignExpiry(
        new Resolution(
            resolution.end(),
            resolution.participants(),
            interleaveExpiry(resolution.events(), expiry)),
        npcIds);
  }

  private static List<RestResolver.Event> interleaveExpiry(
      List<RestResolver.Event> events, List<RestResolver.Event> expiry) {
    if (expiry.isEmpty()) return events;
    int clock =
        java.util.stream.IntStream.range(0, events.size())
                .filter(index -> events.get(index).type().equals("ClockAdvanced"))
                .findFirst()
                .orElse(-1)
            + 1;
    int end = clock;
    while (end < events.size()
        && (events.get(end).type().equals("EffectExpired")
            || events.get(end).type().equals("StableRecovered"))) {
      end++;
    }
    var timed = new ArrayList<>(events.subList(clock, end));
    timed.addAll(expiry);
    timed.sort(
        java.util.Comparator.comparingLong(RestResolver.Event::seconds)
            .thenComparingLong(RestResolver.Event::creationOrder));
    var merged = new ArrayList<>(events.subList(0, clock));
    merged.addAll(timed);
    merged.addAll(events.subList(end, events.size()));
    return List.copyOf(merged);
  }

  private List<Participant> participants(UUID campaign, UUID actor) {
    return party.load(party.sheets(campaign, actor), campaigns.contentFor(campaign, actor));
  }

  private static Change change(
      Resolution result,
      Object report,
      Map<String, Object> reads,
      Set<UUID> npcs,
      List<Event> equipmentEvents) {
    var events =
        result.events().stream()
            .map(
                event -> {
                  var payload = new LinkedHashMap<>(event.data());
                  if (event.character() != null)
                    payload.put(
                        npcs.contains(event.character()) ? "combatantId" : "characterId",
                        event.character());
                  var audience =
                      switch (event.type()) {
                        case "ClockAdvanced",
                            "RestStarted",
                            "RestCompleted",
                            "RestInterrupted",
                            "DawnReached" ->
                            Audience.ALL;
                        default -> Audience.DM;
                      };
                  return new Event(event.type(), event.seconds(), audience, payload);
                })
            .toList();
    var ordered = new ArrayList<Event>();
    for (var event : events) {
      ordered.add(event);
      if (event.type().equals("DawnReached"))
        equipmentEvents.stream()
            .filter(
                recharge ->
                    recharge.type().equals("ItemChargesRestored")
                        && recharge.seconds() == event.seconds())
            .forEach(ordered::add);
    }
    int first = 0;
    while (first < ordered.size() && !ordered.get(first).type().equals("ClockAdvanced")) first++;
    int insertAt = Math.min(ordered.size(), first + 1);
    for (var event : equipmentEvents) {
      if (!event.type().equals("SceneEnvironmentEvent")) continue;
      while (insertAt < ordered.size() && ordered.get(insertAt).seconds() < event.seconds())
        insertAt++;
      ordered.add(insertAt++, event);
    }
    equipmentEvents.stream()
        .filter(
            event ->
                !List.of("ItemChargesRestored", "SceneEnvironmentEvent").contains(event.type()))
        .forEach(ordered::add);
    return new Change(result.end(), null, Audience.DM, Map.of(), report, reads, ordered);
  }

  private static Map<String, Object> readValues(SettingsView effective, List<String> keys) {
    var reads = new LinkedHashMap<String, Object>();
    keys.forEach(key -> reads.put(key, effective.value(key)));
    return reads;
  }

  private static Settings restRules(SettingsView effective) {
    int shortMinutes = 60;
    int longMinutes = 480;
    int intervalHours = 24;
    switch (effective.get("restVariant", String.class)) {
      case "STANDARD" -> {}
      case "EPIC_HEROISM" -> {
        shortMinutes = 5;
        longMinutes = 60;
        intervalHours = 1;
      }
      case "GRITTY_REALISM" -> {
        shortMinutes = 480;
        longMinutes = 10080;
        intervalHours = 168;
      }
      case "CUSTOM" -> {
        shortMinutes = Math.toIntExact(effective.get("shortRestMinutes", Long.class));
        longMinutes = Math.toIntExact(effective.get("longRestMinutes", Long.class));
        intervalHours = Math.toIntExact(effective.get("longRestIntervalHours", Long.class));
      }
      default -> throw new IllegalStateException("Unknown rest variant");
    }
    return new Settings(
        shortMinutes,
        longMinutes,
        intervalHours,
        effective.get("interruptedLongRestGivesShortRest", Boolean.class),
        "FIXED".equals(effective.value("hitDiceMethod")),
        LocalTime.parse(effective.get("startTimeOfDay", String.class)).toSecondOfDay(),
        LocalTime.parse(effective.get("dawnTime", String.class)).toSecondOfDay());
  }

  private record Submission(RestInput input, boolean confirmWarnings) {}

  private record RestSnapshot(
      List<Participant> party,
      Settings rules,
      Preview preview,
      Map<String, Object> reads,
      Map<UUID, StudyItem> studyItems) {}

  private record Prepared(
      Request request,
      List<Participant> party,
      Settings rules,
      Preview preview,
      Map<String, Object> reads,
      Map<UUID, StudyItem> studyItems) {}
}
