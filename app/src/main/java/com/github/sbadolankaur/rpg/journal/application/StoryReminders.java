package com.github.sbadolankaur.rpg.journal.application;

import static com.github.sbadolankaur.rpg.journal.application.JournalAudience.invalid;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.application.ReminderPreview;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder.Decision;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder.Draft;
import com.github.sbadolankaur.rpg.journal.application.StoryReminder.Status;
import com.github.sbadolankaur.rpg.journal.persistence.ReminderStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StoryReminders implements ReminderPreview {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final ReminderStore store;
  private final Journal journal;

  StoryReminders(
      Campaigns campaigns, CampaignCommands commands, ReminderStore store, Journal journal) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.store = store;
    this.journal = journal;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public View view(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    var clock = commands.readClock(campaign, actor);
    return new View(
        store.available(campaign),
        store.next(campaign, clock.gameSeconds()).orElse(null),
        store.scenes(campaign),
        clock.version());
  }

  @Override
  @Transactional(readOnly = true)
  public List<Crossing> crossings(UUID campaign, UUID actor, long start, long end) {
    campaigns.requireDm(campaign, actor);
    return store.crossings(campaign, start, end);
  }

  @Override
  @Transactional(readOnly = true)
  public java.util.Optional<Offer> next(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    long now = commands.readClock(campaign, actor).gameSeconds();
    return store
        .next(campaign, now)
        .map(reminder -> new Offer(reminder.id(), reminder.draft().note()));
  }

  public Reply create(UUID campaign, UUID actor, Envelope envelope, Draft draft) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.REMINDER_CREATE,
        draft,
        clock -> {
          if (draft.sceneId() != null && !store.hasScene(campaign, draft.sceneId())) {
            throw invalid("sceneId", "INCORRECT");
          }
          journal.requirePlayers(campaign, draft.audience());
          UUID id = commands.newActionId();
          store.create(campaign, id, draft, clock.gameSeconds());
          var result = Map.of("reminderId", id);
          return Change.at(clock, "ReminderCreated", Audience.DM, result, result);
        });
  }

  public Reply decide(UUID campaign, UUID actor, Envelope envelope, UUID id, Decision decision) {
    if (decision == null) throw invalid("decision", "REQUIRED");
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.REMINDER_DECIDE,
        new Choice(id, decision),
        clock -> {
          var reminder =
              store
                  .find(campaign, id)
                  .orElseThrow(() -> new CampaignException(CampaignException.Code.NOT_FOUND));
          Status next =
              switch (decision) {
                case REVEAL -> Status.REVEALED;
                case LATER -> Status.LATER;
                case DISMISS -> Status.DISMISSED;
              };
          var result = Map.of("reminderId", id, "status", next.name());
          if (reminder.status() == next) return Change.unchanged(clock, result);
          if (reminder.status() == Status.REVEALED || reminder.status() == Status.DISMISSED) {
            throw CampaignException.ruleRefusal(
                new CampaignException.FieldError("decision", "INCORRECT"));
          }
          UUID entryId = null;
          if (decision == Decision.REVEAL) {
            var draft = reminder.draft();
            if (draft.publicText().isEmpty()) throw invalid("publicText", "REQUIRED");
            if (draft.audience().scope() == JournalAudience.Scope.DM)
              throw invalid("audience", "INCORRECT");
            journal.requirePlayers(campaign, draft.audience());
            entryId =
                journal.publish(
                    campaign,
                    new JournalEntry.Draft(
                        JournalEntry.Kind.ENTRY,
                        "Reminder",
                        draft.publicText(),
                        clock.gameSeconds(),
                        draft.audience(),
                        null),
                    clock.gameSeconds());
          }
          store.mark(campaign, id, next, entryId);
          return Change.at(clock, "ReminderDecided", Audience.DM, result, result);
        });
  }

  public record View(
      List<StoryReminder> available,
      StoryReminder next,
      List<ReminderStore.SceneChoice> scenes,
      long version) {}

  private record Choice(UUID reminderId, Decision decision) {}
}
