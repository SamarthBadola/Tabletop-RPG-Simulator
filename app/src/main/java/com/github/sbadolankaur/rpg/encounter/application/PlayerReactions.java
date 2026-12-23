package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.persistence.CampaignStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore.Window;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Disclosure;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlayerReactions {
  private final Campaigns campaigns;
  private final CampaignStore members;
  private final CampaignCommands commands;
  private final ReactionStore reactions;
  private final boolean enabled;
  private final ObjectProvider<PlayerViewFilter> views;

  PlayerReactions(
      Campaigns campaigns,
      CampaignStore members,
      CampaignCommands commands,
      ReactionStore reactions,
      ObjectProvider<PlayerViewFilter> views,
      @Value("${features.player-live-view:false}") boolean enabled) {
    this.campaigns = campaigns;
    this.members = members;
    this.commands = commands;
    this.reactions = reactions;
    this.views = views;
    this.enabled = enabled;
  }

  boolean isDm(UUID campaign, UUID actor, EncounterCommands.ReactionAnswer answer) {
    var member =
        members
            .findFor(campaign, actor)
            .orElseThrow(() -> new CampaignException(Code.REACTION_NOT_PERMITTED));
    if (member.role() == Role.DM) return true;
    if (!enabled || answer.kind() == EncounterCommands.AnswerKind.CANCEL)
      throw new CampaignException(Code.REACTION_NOT_PERMITTED);
    return false;
  }

  void requireOwner(UUID campaign, UUID encounter, UUID decider, UUID actor) {
    if (decider == null
        || reactions.owner(campaign, encounter, decider).filter(actor::equals).isEmpty())
      throw new CampaignException(Code.REACTION_NOT_PERMITTED);
  }

  void requireVisibleChoice(Window window, UUID actor, String key) {
    if (key != null && !visibleChoice(window, actor, key)) {
      throw new CampaignException(Code.REACTION_OPTION_INVALID);
    }
  }

  private boolean visibleChoice(Window window, UUID actor, String key) {
    if (!window.prompt().followUp() || window.encounter() == null) return true;
    UUID target;
    try {
      target = UUID.fromString(key);
    } catch (IllegalArgumentException localChoice) {
      return true;
    }
    return views
        .getObject()
        .encounter(window.campaign(), window.encounter(), actor)
        .creatures()
        .stream()
        .anyMatch(creature -> creature.id().equals(target));
  }

  UUID dm(UUID campaign) {
    return members
        .dungeonMaster(campaign)
        .orElseThrow(() -> new CampaignException(Code.REACTION_NOT_PERMITTED));
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public View current(UUID campaign, UUID actor) {
    if (!enabled || campaigns.requireMember(campaign, actor).role() != Role.PLAYER) return null;
    for (var window : reactions.openWindows(campaign)) {
      var prompt = window.prompt();
      if (reactions
          .owner(campaign, window.encounter(), prompt.decider())
          .filter(actor::equals)
          .isEmpty()) continue;
      var options =
          prompt.options().stream()
              .filter(option -> visibleChoice(window, actor, option.key()))
              .map(
                  option ->
                      new Option(option.key(), option.label(), option.reaction(), option.units()))
              .toList();
      if (options.isEmpty() && prompt.followUp()) continue;
      long version =
          window.encounter() == null
              ? commands.readClock(campaign, actor).version()
              : window.version();
      return new View(
          window.id(),
          version,
          commands.newActionId(),
          prompt.decider(),
          prompt.followUp(),
          prompt.disclosure(),
          options);
    }
    return null;
  }

  public record View(
      UUID id,
      long version,
      UUID actionId,
      UUID decider,
      boolean followUp,
      Disclosure disclosure,
      List<Option> options) {}

  public record Option(String key, String label, boolean reaction, int units) {}
}
