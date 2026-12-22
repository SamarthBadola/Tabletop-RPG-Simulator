package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.identity.application.AccountDirectory;
import jakarta.servlet.http.HttpServletRequest;
import java.io.Serializable;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;

@Component
@ConditionalOnProperty("features.player-live-view")
class SettingDecisionPanel {
  private static final String HOLD = SettingDecisionPanel.class.getName() + ".hold";
  private static final Pattern ROUTE =
      Pattern.compile(
          "/campaigns/([0-9a-fA-F-]{36})/(encounters/[^/]+/[^/]+|scenes/[^/]+/[^/]+|rests(?:/previews|/openings)?)");

  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CampaignSettings settings;
  private final AccountDirectory accounts;

  SettingDecisionPanel(
      Campaigns campaigns,
      CampaignCommands commands,
      CampaignSettings settings,
      AccountDirectory accounts) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.settings = settings;
    this.accounts = accounts;
  }

  ModelAndView hold(HttpServletRequest request, Principal principal, CampaignException failure) {
    if (principal == null || !"POST".equals(request.getMethod())) return null;
    String path = request.getRequestURI().substring(request.getContextPath().length());
    var route = ROUTE.matcher(path);
    if (!route.matches()
        || !(failure.details().get("settingKeys") instanceof List<?> keys)
        || keys.isEmpty()
        || !(keys.getFirst() instanceof String key)) return null;
    UUID campaign = UUID.fromString(route.group(1));
    UUID actor = CampaignWeb.actor(accounts, principal);
    var definition =
        settings.panel(campaign, actor).rows().stream()
            .map(CampaignSettings.SettingRow::definition)
            .filter(row -> row.key().equals(key))
            .findFirst()
            .orElseThrow();

    Map<String, List<String>> fields = new LinkedHashMap<>();
    request
        .getParameterMap()
        .forEach(
            (name, values) -> {
              if (!"_csrf".equals(name)) fields.put(name, List.of(values));
            });
    UUID action =
        fields.containsKey("actionId")
            ? UUID.fromString(fields.get("actionId").getFirst())
            : commands.newActionId();
    fields.put("actionId", List.of(action.toString()));
    var held = new Held(campaign, actor, action, path, key, fields);
    request.getSession().setAttribute(HOLD, held);
    var view = panel(campaign, actor, action, definition);
    view.setStatus(HttpStatus.CONFLICT);
    return view;
  }

  ModelAndView pending(HttpServletRequest request, UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    if (request.getSession(false) == null
        || !(request.getSession(false).getAttribute(HOLD) instanceof Held held)
        || !campaign.equals(held.campaign())
        || !actor.equals(held.actor())) {
      throw new CampaignException(Code.NOT_FOUND);
    }
    var definition =
        settings.panel(campaign, actor).rows().stream()
            .map(CampaignSettings.SettingRow::definition)
            .filter(row -> row.key().equals(held.key()))
            .findFirst()
            .orElseThrow();
    return panel(campaign, actor, held.action(), definition);
  }

  private ModelAndView panel(
      UUID campaign,
      UUID actor,
      UUID action,
      com.github.sbadolankaur.rpg.campaign.application.SettingsRegistry.Definition definition) {
    var view = new ModelAndView("setting-decision");
    view.addObject("campaignId", campaign);
    view.addObject("pendingUrl", "/campaigns/" + campaign + "/settings/pending");
    view.addObject("setting", definition);
    view.addObject("heldActionId", action);
    view.addObject("decisionActionId", commands.newActionId());
    view.addObject("version", commands.readClock(campaign, actor).version());
    return view;
  }

  ModelAndView decide(
      HttpServletRequest request,
      UUID campaign,
      UUID actor,
      String key,
      Envelope envelope,
      UUID action,
      String mode,
      String value) {
    campaigns.requireDm(campaign, actor);
    if (request.getSession(false) == null
        || !(request.getSession(false).getAttribute(HOLD) instanceof Held held)
        || !campaign.equals(held.campaign())
        || !actor.equals(held.actor())
        || !action.equals(held.action())
        || !key.equals(held.key())) {
      throw new CampaignException(Code.SETTING_INVALID);
    }
    if (mode == null) throw new CampaignException(Code.SETTING_INVALID);
    var reply =
        switch (mode) {
          case "option" -> settings.decide(campaign, actor, envelope, key, value);
          case "once" -> settings.useDefaultOnce(campaign, actor, envelope, key, action);
          case "always" -> settings.mode(campaign, actor, envelope, "DEFAULTS_ONLY");
          default -> throw new CampaignException(Code.SETTING_INVALID);
        };
    var fields = new LinkedHashMap<>(held.fields());
    if (!held.path().startsWith("/campaigns/" + campaign + "/encounters/")
        && List.of(Long.toString(envelope.expectedVersion()))
            .equals(fields.get("expectedVersion"))) {
      fields.put("expectedVersion", List.of(Long.toString(reply.version())));
    }
    var view = new ModelAndView("setting-decision");
    view.addObject("retryPath", held.path());
    view.addObject("retryFields", fields);
    return view;
  }

  private record Held(
      UUID campaign,
      UUID actor,
      UUID action,
      String path,
      String key,
      Map<String, List<String>> fields)
      implements Serializable {}
}
