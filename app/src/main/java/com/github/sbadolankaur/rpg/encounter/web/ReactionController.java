package com.github.sbadolankaur.rpg.encounter.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.web.CampaignWeb;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.AnswerKind;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.ReactionAnswer;
import com.github.sbadolankaur.rpg.encounter.application.PlayerReactions;
import com.github.sbadolankaur.rpg.encounter.application.SceneRolls;
import com.github.sbadolankaur.rpg.encounter.web.EncounterController.Fields;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.UUID;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/campaigns/{campaign}/reactions/{windowId}")
class ReactionController {
  private final EncounterCommands commands;
  private final EncounterController encounters;
  private final AccountDirectory accounts;
  private final Campaigns campaigns;
  private final PlayerReactions playerReactions;
  private final SceneRolls scenes;
  private final SceneRollController sceneController;

  ReactionController(
      EncounterCommands commands,
      EncounterController encounters,
      AccountDirectory accounts,
      Campaigns campaigns,
      PlayerReactions playerReactions,
      SceneRolls scenes,
      SceneRollController sceneController) {
    this.commands = commands;
    this.encounters = encounters;
    this.accounts = accounts;
    this.campaigns = campaigns;
    this.playerReactions = playerReactions;
    this.scenes = scenes;
    this.sceneController = sceneController;
  }

  @PostMapping("/{route:answers|follow-ups|cancellations}")
  Object decide(
      @PathVariable UUID campaign,
      @PathVariable UUID windowId,
      @PathVariable String route,
      @RequestParam MultiValueMap<String, String> fields,
      Principal principal,
      HttpServletRequest request,
      Model model) {
    UUID actor = CampaignWeb.actor(accounts, principal);
    var form = new Fields(fields);
    var answer =
        switch (route) {
          case "answers" -> answer(form);
          case "follow-ups" -> {
            String option = form.optional("optionKey");
            if (option == null)
              throw new CampaignException(CampaignException.Code.REACTION_OPTION_INVALID);
            yield new ReactionAnswer(AnswerKind.FOLLOW_UP, form.uuid("deciderId"), option, null);
          }
          case "cancellations" ->
              new ReactionAnswer(AnswerKind.CANCEL, null, null, form.optional("reason"));
          default -> throw new IllegalStateException("Unexpected reaction route");
        };
    var envelope = form.envelope();
    if (scenes.owns(campaign, windowId, envelope.actionId())) {
      var reply = scenes.answer(campaign, windowId, actor, envelope, answer);
      if (campaigns.requireMember(campaign, actor).role() == Role.PLAYER)
        return playerReply(campaign, actor, request, model);
      UUID scene = UUID.fromString(reply.data().path("sceneId").asString());
      return sceneController.updated(campaign, scene, actor, request, model, reply);
    }
    var reply = commands.answer(campaign, windowId, actor, envelope, answer);
    if (campaigns.requireMember(campaign, actor).role() == Role.PLAYER)
      return playerReply(campaign, actor, request, model);
    UUID encounter = UUID.fromString(reply.data().path("encounterId").asString());
    return encounters.updated(campaign, encounter, actor, request, model, reply, "workspace");
  }

  private Object playerReply(UUID campaign, UUID actor, HttpServletRequest request, Model model) {
    model.addAttribute("campaignId", campaign);
    model.addAttribute("playerReaction", playerReactions.current(campaign, actor));
    return CampaignWeb.region(
        request, "player-reaction :: reaction", "/campaigns/" + campaign + "/table");
  }

  private static ReactionAnswer answer(Fields form) {
    String choice = form.optional("choice");
    String option = form.optional("optionKey");
    String slotLevel = form.optional("slotLevel");
    if (slotLevel != null) {
      if (!slotLevel.matches("[1-9]") || option != null && !"divine-smite".equals(option))
        throw new CampaignException(CampaignException.Code.REACTION_OPTION_INVALID);
      option = slotLevel;
    }
    if (("use".equals(choice) && option == null)
        || ("pass".equals(choice) && option != null)
        || !("use".equals(choice) || "pass".equals(choice))) {
      throw new CampaignException(CampaignException.Code.REACTION_OPTION_INVALID);
    }
    return new ReactionAnswer(AnswerKind.ANSWER, form.uuid("deciderId"), option, null);
  }
}
