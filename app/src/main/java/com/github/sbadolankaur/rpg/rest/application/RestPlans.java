package com.github.sbadolankaur.rpg.rest.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.PlayerRestView;
import com.github.sbadolankaur.rpg.campaign.persistence.CampaignStore;
import com.github.sbadolankaur.rpg.campaign.persistence.CommandStore;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import com.github.sbadolankaur.rpg.rest.application.RestInput.PlayerPlan;
import com.github.sbadolankaur.rpg.rest.persistence.RestDraftStore;
import com.github.sbadolankaur.rpg.rest.persistence.RestDraftStore.Draft;
import com.github.sbadolankaur.rpg.rest.persistence.RestDraftStore.Invite;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty("features.player-live-view")
public class RestPlans implements PlayerRestView {
  private final Campaigns campaigns;
  private final CampaignStore members;
  private final CampaignCommands commands;
  private final CommandStore clocks;
  private final CampaignRests rests;
  private final CharacterStore characters;
  private final RestDraftStore drafts;
  private final EncounterNotifier notifier;

  RestPlans(
      Campaigns campaigns,
      CampaignStore members,
      CampaignCommands commands,
      CommandStore clocks,
      CampaignRests rests,
      CharacterStore characters,
      RestDraftStore drafts,
      EncounterNotifier notifier) {
    this.campaigns = campaigns;
    this.members = members;
    this.commands = commands;
    this.clocks = clocks;
    this.rests = rests;
    this.characters = characters;
    this.drafts = drafts;
    this.notifier = notifier;
  }

  public Reply open(UUID campaign, UUID actor, Envelope key, UUID restId, RestInput input) {
    return commands.run(
        campaign,
        actor,
        key,
        Kind.REST_OPEN,
        new Opening(restId, input),
        clock -> {
          var previous = drafts.read(campaign).orElse(null);
          if (previous == null ? restId != null : !previous.id().equals(restId))
            throw new CampaignException(Code.REST_NOT_ALLOWED);
          var preview = rests.preview(campaign, actor, input).preview();
          var invites = new TreeMap<UUID, Invite>();
          if (preview.benefit() != null) {
            for (var participant : preview.participants()) {
              if (!participant.warnings().isEmpty()) continue;
              var character = characters.find(campaign, participant.id()).orElseThrow();
              UUID owner = character.owner();
              if (owner == null
                  || members
                      .findFor(campaign, owner)
                      .map(view -> view.role() != Role.PLAYER)
                      .orElse(true)) continue;
              var old = previous == null ? null : previous.invites().get(participant.id());
              boolean retain =
                  old != null && old.owner().equals(owner) && previous.input().equals(input);
              invites.put(participant.id(), retain ? old : new Invite(owner, null));
            }
          }
          UUID id = previous == null ? commands.newActionId() : previous.id();
          var next = new Draft(id, input, invites);
          drafts.save(campaign, next);
          var owners = new LinkedHashSet<>(next.owners());
          if (previous != null) owners.addAll(previous.owners());
          owners.forEach(owner -> signal(campaign, Audience.PLAYERS, owner));
          if (owners.isEmpty()) signal(campaign, Audience.DM, null);
          return Change.unchanged(clock, status(next));
        });
  }

  @Transactional
  public Reply plan(
      UUID campaign, UUID actor, Envelope key, UUID restId, UUID character, PlayerPlan plan) {
    requirePlayer(campaign, actor);
    // Ownership is checked under the campaign lock before the stored reply can be returned.
    clocks.clock(campaign, true);
    requireOwner(campaign, actor, character);
    return commands.runForMember(
        campaign,
        actor,
        key,
        Kind.REST_PLAN,
        new Planning(restId, character, plan),
        clock -> {
          var draft = requireDraft(campaign, restId);
          var invitation = draft.invites().get(character);
          if (invitation == null || !actor.equals(invitation.owner()))
            throw new CampaignException(Code.FORBIDDEN);
          UUID dm =
              members
                  .dungeonMaster(campaign)
                  .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
          rests.preview(campaign, dm, draft.input().withPlan(character, plan));
          var invites = new TreeMap<>(draft.invites());
          invites.put(character, new Invite(actor, plan));
          drafts.save(campaign, new Draft(restId, draft.input(), invites));
          signal(campaign, Audience.PLAYERS, actor);
          return Change.unchanged(clock, plan);
        });
  }

  public Reply cancel(UUID campaign, UUID actor, Envelope key, UUID restId) {
    return commands.run(
        campaign,
        actor,
        key,
        Kind.REST_CANCEL,
        restId,
        clock -> {
          var draft = requireDraft(campaign, restId);
          commands.closeRestPlanning(campaign);
          if (draft.owners().isEmpty()) signal(campaign, Audience.DM, null);
          return Change.unchanged(clock, Map.of("restId", restId, "closed", true));
        });
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<Invitation> invitations(UUID campaign, UUID actor) {
    if (campaigns.requireMember(campaign, actor).role() != Role.PLAYER) return List.of();
    var draft = drafts.read(campaign).orElse(null);
    if (draft == null) return List.of();
    long version = commands.readClock(campaign, actor).version();
    List<Invitation> result = new ArrayList<>();
    for (UUID character : draft.input().participantIds()) {
      var invite = draft.invites().get(character);
      if (invite == null || !actor.equals(invite.owner())) continue;
      var header = characters.find(campaign, character).orElse(null);
      if (header == null || !actor.equals(header.owner())) continue;
      var plan = invite.plan();
      result.add(
          new Invitation(
              draft.id(),
              character,
              header.name(),
              draft.input().kind().name(),
              plan == null ? null : plan.spendCount(),
              plan == null ? null : plan.spendUntil(),
              plan != null,
              version,
              commands.newActionId()));
    }
    return List.copyOf(result);
  }

  private Draft requireDraft(UUID campaign, UUID id) {
    return drafts
        .read(campaign)
        .filter(draft -> draft.id().equals(id))
        .orElseThrow(() -> new CampaignException(Code.REST_NOT_ALLOWED));
  }

  private void requirePlayer(UUID campaign, UUID actor) {
    if (campaigns.requireMember(campaign, actor).role() != Role.PLAYER)
      throw new CampaignException(Code.FORBIDDEN);
  }

  private void requireOwner(UUID campaign, UUID actor, UUID character) {
    if (characters
        .find(campaign, character)
        .filter(header -> actor.equals(header.owner()))
        .isEmpty()) throw new CampaignException(Code.FORBIDDEN);
  }

  private void signal(UUID campaign, Audience audience, UUID recipient) {
    notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, audience.name(), recipient);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Review status(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return drafts
        .read(campaign)
        .map(
            draft ->
                new Review(
                    draft.id(),
                    draft.input().kind().name(),
                    status(draft).replies(),
                    commands.readClock(campaign, actor).version(),
                    commands.newActionId()))
        .orElse(null);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public java.util.Optional<ReviewInput> reviewInput(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return drafts
        .read(campaign)
        .map(
            draft -> {
              RestInput input = draft.input();
              for (var entry : draft.invites().entrySet()) {
                if (entry.getValue().plan() != null) {
                  input = input.withPlan(entry.getKey(), entry.getValue().plan());
                }
              }
              return new ReviewInput(
                  draft.id(),
                  input,
                  status(draft).replies(),
                  commands.readClock(campaign, actor).version());
            });
  }

  public record ReviewInput(UUID id, RestInput input, Map<UUID, Boolean> replies, long version) {
    public long replied() {
      return replies.values().stream().filter(Boolean::booleanValue).count();
    }
  }

  public record Review(
      UUID id, String kind, Map<UUID, Boolean> replies, long version, UUID actionId) {
    public long replied() {
      return replies.values().stream().filter(Boolean::booleanValue).count();
    }
  }

  private static Status status(Draft draft) {
    var replies = new TreeMap<UUID, Boolean>();
    draft.invites().forEach((character, invite) -> replies.put(character, invite.plan() != null));
    return new Status(draft.id(), replies);
  }

  private record Opening(UUID restId, RestInput input) {}

  private record Planning(UUID restId, UUID character, PlayerPlan plan) {}

  public record Status(UUID restId, Map<UUID, Boolean> replies) {}
}
