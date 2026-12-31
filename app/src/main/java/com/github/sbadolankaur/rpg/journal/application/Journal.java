package com.github.sbadolankaur.rpg.journal.application;

import static com.github.sbadolankaur.rpg.journal.application.JournalAudience.invalid;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.journal.application.JournalAudience.Scope;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Draft;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Member;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Page;
import com.github.sbadolankaur.rpg.journal.application.JournalEntry.Status;
import com.github.sbadolankaur.rpg.journal.persistence.JournalStore;
import com.github.sbadolankaur.rpg.journal.persistence.JournalStore.Position;
import com.github.sbadolankaur.rpg.platform.live.EncounterNotifier;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Journal {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final JournalStore store;
  private final EncounterNotifier notifier;

  Journal(
      Campaigns campaigns,
      CampaignCommands commands,
      JournalStore store,
      EncounterNotifier notifier) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.store = store;
    this.notifier = notifier;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Page page(
      UUID campaign, UUID viewer, String before, JournalEntry.Kind kind, Status status, int limit) {
    boolean dm = campaigns.requireMember(campaign, viewer).role() == Role.DM;
    if (limit < 1 || limit > 200) throw invalid("limit", "OUT_OF_RANGE");
    Position cursor =
        before == null
            ? new Position(Long.MAX_VALUE, Long.MAX_VALUE)
            : position(campaign, viewer, dm, before);
    var found = store.page(campaign, viewer, dm, cursor, kind, status, limit + 1);
    var page = found.subList(0, Math.min(found.size(), limit));
    var next =
        found.size() <= limit
            ? null
            : dm ? Long.toString(page.getLast().sequence()) : page.getLast().id().toString();
    return new Page(
        dm ? List.copyOf(page) : page.stream().map(JournalEntry.Dm::playerView).toList(), next);
  }

  public List<Member> players(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return store.players(campaign);
  }

  public Reply save(UUID campaign, UUID actor, Envelope envelope, UUID entryId, Draft draft) {
    boolean edit = entryId != null;
    return commands.run(
        campaign,
        actor,
        envelope,
        edit ? Kind.JOURNAL_EDIT : Kind.JOURNAL_CREATE,
        new Save(entryId, draft),
        clock -> {
          var previous =
              edit
                  ? store
                      .find(campaign, entryId)
                      .orElseThrow(() -> new CampaignException(CampaignException.Code.NOT_FOUND))
                  : null;
          UUID id = edit ? entryId : commands.newActionId();
          long time =
              draft.gameTime() == null
                  ? previous == null ? clock.gameSeconds() : previous.gameTime()
                  : draft.gameTime();
          var audience = draft.audience();
          requirePlayers(campaign, audience);
          store.save(campaign, id, draft, time, edit);
          signal(campaign, audience, previous == null ? null : previous.audience());
          var result = Map.of("entryId", id);
          return Change.at(
              clock,
              edit ? "JournalEntryEdited" : "JournalEntryCreated",
              Audience.DM,
              result,
              result);
        });
  }

  void requirePlayers(UUID campaign, JournalAudience audience) {
    if (audience.scope() == Scope.PLAYERS) {
      var members = store.players(campaign).stream().map(Member::id).toList();
      if (!members.containsAll(audience.players())) throw invalid("playerIds", "INCORRECT");
    }
  }

  UUID publish(UUID campaign, Draft draft, long time) {
    UUID id = commands.newActionId();
    store.save(campaign, id, draft, time, false);
    signal(campaign, draft.audience(), null);
    return id;
  }

  private void signal(UUID campaign, JournalAudience current, JournalAudience previous) {
    if (current.scope() == Scope.ALL || previous != null && previous.scope() == Scope.ALL) {
      notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, Audience.ALL.name(), null);
      return;
    }
    var recipients = new LinkedHashSet<>(current.players());
    if (previous != null) recipients.addAll(previous.players());
    for (UUID viewer : recipients) {
      notifier.changed(EncounterNotifier.Scope.CAMPAIGN, campaign, Audience.PLAYERS.name(), viewer);
    }
  }

  private Position position(UUID campaign, UUID viewer, boolean dm, String before) {
    try {
      if (dm && before.matches("[1-9][0-9]{0,18}")) {
        return store
            .cursor(campaign, viewer, true, null, Long.parseLong(before))
            .orElseThrow(() -> invalid("before", "INCORRECT"));
      }
      if (!dm && before.length() == 36) {
        return store
            .cursor(campaign, viewer, false, UUID.fromString(before), null)
            .orElseThrow(() -> invalid("before", "INCORRECT"));
      }
    } catch (IllegalArgumentException invalidCursor) {
      throw invalid("before", "INCORRECT");
    }
    throw invalid("before", "INCORRECT");
  }

  private record Save(UUID entryId, Draft draft) {}
}
