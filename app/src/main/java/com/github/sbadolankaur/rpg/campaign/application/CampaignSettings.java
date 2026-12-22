package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Clock;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.SettingsRegistry.Definition;
import com.github.sbadolankaur.rpg.campaign.persistence.SettingsStore;
import com.github.sbadolankaur.rpg.engine.kernel.SettingsView;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CampaignSettings {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final SettingsStore store;
  private final JsonMapper json;
  private final boolean mappedLightingEnabled;

  public CampaignSettings(
      Campaigns campaigns,
      CampaignCommands commands,
      SettingsStore store,
      JsonMapper json,
      @org.springframework.beans.factory.annotation.Value("${app.mapped-lighting.enabled:false}")
          boolean mappedLightingEnabled) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.store = store;
    this.json = json;
    this.mappedLightingEnabled = mappedLightingEnabled;
  }

  @Transactional(readOnly = true)
  public Panel panel(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    var decisions = store.decisions(campaign);
    var rows =
        SettingsRegistry.all().stream()
            .map(this::availableOptions)
            .map(definition -> row(definition, decisions))
            .toList();
    var setup = store.setup(campaign);
    return new Panel(setup.step(), setup.mode(), rows);
  }

  public Reply decide(UUID campaign, UUID actor, Envelope envelope, String key, String value) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SETTING_DECIDE,
        new Input(key, value),
        clock ->
            change(
                campaign,
                actor,
                clock,
                SettingsRegistry.require(key),
                value,
                false,
                "PANEL",
                null));
  }

  public Reply useDefaultOnce(
      UUID campaign, UUID actor, Envelope envelope, String key, UUID pendingAction) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SETTING_DECIDE,
        new DefaultOnce(key, pendingAction),
        clock -> {
          var definition = SettingsRegistry.require(key);
          if (definition.tier() != SettingsRegistry.Tier.ASK_ON_FIRST_USE
              || pendingAction == null) {
            throw new CampaignException(CampaignException.Code.SETTING_INVALID);
          }
          store.grantDefault(campaign, actor, pendingAction, key);
          return Change.unchanged(clock, Map.of("key", key, "value", definition.defaultValue()));
        });
  }

  public Reply reset(UUID campaign, UUID actor, Envelope envelope, String key) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SETTING_RESET,
        key,
        clock ->
            change(
                campaign, actor, clock, SettingsRegistry.require(key), null, true, "PANEL", null));
  }

  public Reply mode(UUID campaign, UUID actor, Envelope envelope, String mode) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SETTING_MODE,
        mode,
        clock -> {
          if (!java.util.Set.of("CONFIGURE_NOW", "DEFAULTS_ONLY", "ASK_AS_NEEDED").contains(mode)) {
            throw new CampaignException(CampaignException.Code.SETTING_INVALID);
          }
          String oldMode = store.setup(campaign).mode();
          store.mode(campaign, mode);
          var payload =
              Map.of("oldValue", oldMode, "newValue", mode, "decidedBy", actor, "source", "PANEL");
          return Change.at(clock, "SettingModeChanged", Audience.DM, payload, Map.of("mode", mode))
              .withSettingsRead(Map.of("settingsMode", oldMode));
        });
  }

  public Reply setup(
      UUID campaign, UUID actor, Envelope envelope, int step, boolean skip, String value) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SETUP,
        new SetupInput(step, skip, value),
        clock -> {
          if (step < 1 || step > SettingsRegistry.WIZARD_KEYS.size() || (skip && step != 1)) {
            throw new CampaignException(CampaignException.Code.VALIDATION_FAILED);
          }
          if (store.setup(campaign).step() != step) {
            throw new CampaignException(CampaignException.Code.CAMPAIGN_VERSION_CONFLICT);
          }
          int next = skip ? SettingsRegistry.WIZARD_KEYS.size() + 1 : step + 1;
          store.setupStep(campaign, next);
          if (skip) {
            return Change.unchanged(clock, Map.of("step", next));
          }
          Definition definition =
              SettingsRegistry.require(SettingsRegistry.WIZARD_KEYS.get(step - 1));
          return change(campaign, actor, clock, definition, value, false, "WIZARD", next);
        });
  }

  /**
   * Moves the wizard one step back or forward without changing any answer. Forward is allowed only
   * from a step that already has an answer, which is the same as a step the person has already
   * completed, so the arrow never skips the check that the Next button makes.
   */
  public Reply setupMove(UUID campaign, UUID actor, Envelope envelope, int step, boolean forward) {
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.SETUP,
        new SetupMove(step, forward),
        clock -> {
          int last = SettingsRegistry.WIZARD_KEYS.size();
          if (step < 1 || step > last || (forward ? step == last : step == 1)) {
            throw new CampaignException(CampaignException.Code.VALIDATION_FAILED);
          }
          if (store.setup(campaign).step() != step) {
            throw new CampaignException(CampaignException.Code.CAMPAIGN_VERSION_CONFLICT);
          }
          if (forward
              && !store
                  .decisions(campaign)
                  .containsKey(SettingsRegistry.WIZARD_KEYS.get(step - 1))) {
            throw new CampaignException(CampaignException.Code.VALIDATION_FAILED);
          }
          int target = forward ? step + 1 : step - 1;
          store.setupStep(campaign, target);
          return Change.unchanged(clock, Map.of("step", target));
        });
  }

  private Change change(
      UUID campaign,
      UUID actor,
      Clock clock,
      Definition definition,
      String value,
      boolean reset,
      String source,
      Integer setupStep) {
    Object prior = snapshot(campaign).value(definition.key());
    Object next = reset ? definition.defaultValue() : definition.parse(value);
    if (!mappedLightingEnabled
        && "lightingMode".equals(definition.key())
        && "AUTOMATIC".equals(next))
      throw new CampaignException(CampaignException.Code.SETTING_INVALID);
    var now = OffsetDateTime.now(ZoneOffset.UTC);
    if (reset) {
      store.reset(campaign, definition.key());
    } else {
      store.save(
          campaign,
          definition.key(),
          json.writeValueAsString(next),
          source,
          actor,
          now,
          clock.gameSeconds());
    }
    var payload =
        Map.of(
            "key",
            definition.key(),
            "oldValue",
            prior,
            "newValue",
            next,
            "decidedBy",
            actor,
            "source",
            source,
            "decidedAt",
            now.toString(),
            "isDefault",
            reset);
    Object result = setupStep == null ? payload : Map.of("step", setupStep, "setting", payload);
    return Change.at(clock, "SettingDecided", Audience.DM, payload, result)
        .withSettingsRead(Map.of(definition.key(), prior));
  }

  @Transactional(readOnly = true)
  public SettingsView effective(UUID campaign, UUID actor) {
    campaigns.requireMember(campaign, actor);
    return snapshot(campaign);
  }

  public void requireDecisions(UUID campaign, UUID actor, List<String> used, UUID actionId) {
    campaigns.requireDm(campaign, actor);
    if (used.isEmpty() || !"ASK_AS_NEEDED".equals(store.setup(campaign).mode())) return;
    var decisions = store.decisions(campaign);
    var missing =
        used.stream()
            .distinct()
            .filter(
                key ->
                    SettingsRegistry.require(key).tier() == SettingsRegistry.Tier.ASK_ON_FIRST_USE)
            .filter(key -> !decisions.containsKey(key))
            .filter(
                key -> actionId == null || !store.hasDefaultGrant(campaign, actor, actionId, key))
            .toList();
    if (!missing.isEmpty()) {
      throw new CampaignException(
          CampaignException.Code.SETTING_DECISION_REQUIRED,
          Map.of(
              "settingKeys",
              missing,
              "settings",
              missing.stream()
                  .map(SettingsRegistry::require)
                  .map(this::availableOptions)
                  .map(
                      definition ->
                          Map.of(
                              "key",
                              definition.key(),
                              "label",
                              definition.label(),
                              "default",
                              definition.defaultValue(),
                              "options",
                              definition.options(),
                              "explanation",
                              definition.explanation()))
                  .toList()));
    }
  }

  public SettingsView pinned(JsonNode recorded) {
    Map<String, Object> values = new LinkedHashMap<>();
    for (Definition definition : SettingsRegistry.all()) {
      var value = recorded.path(definition.key());
      values.put(
          definition.key(),
          value.isMissingNode() ? definition.defaultValue() : definition.parse(value.asString()));
    }
    return new SettingsView(values);
  }

  private SettingsView snapshot(UUID campaign) {
    var decisions = store.decisions(campaign);
    Map<String, Object> values = new LinkedHashMap<>();
    for (Definition definition : SettingsRegistry.all()) {
      values.put(definition.key(), definition.parse(row(definition, decisions).text()));
    }
    return new SettingsView(values);
  }

  private SettingRow row(Definition definition, Map<String, SettingsStore.Decision> decisions) {
    var decision = decisions.get(definition.key());
    if (decision == null) {
      return new SettingRow(
          definition, json.valueToTree(definition.defaultValue()), true, null, null, null);
    }
    return new SettingRow(
        definition,
        json.readTree(decision.valueJson()),
        false,
        decision.decidedBy(),
        decision.decidedAt(),
        decision.source());
  }

  private Definition availableOptions(Definition definition) {
    if (mappedLightingEnabled || !"lightingMode".equals(definition.key())) return definition;
    return new Definition(
        definition.key(),
        definition.label(),
        definition.type(),
        definition.tier(),
        definition.defaultValue(),
        definition.explanation(),
        Map.of("DM_ONLY", definition.options().get("DM_ONLY")),
        definition.parser());
  }

  private record Input(String key, String value) {}

  private record DefaultOnce(String key, UUID actionId) {}

  private record SetupInput(int step, boolean skip, String value) {}

  private record SetupMove(int step, boolean forward) {}

  @Transactional(readOnly = true)
  public List<PublicRule> publicRules(UUID campaign, UUID actor) {
    campaigns.requireMember(campaign, actor);
    var decisions = store.decisions(campaign);
    return SettingsRegistry.all().stream()
        .map(
            definition -> {
              var row = row(definition, decisions);
              String description = definition.options().get(row.text());
              if (description == null) {
                String value =
                    switch (row.text()) {
                      case "true" -> "Yes";
                      case "false" -> "No";
                      default -> row.text();
                    };
                description = value + ". " + definition.explanation();
              }
              return new PublicRule(
                  definition.label(),
                  description,
                  row.isDefault() ? "Default rule" : "Campaign rule");
            })
        .toList();
  }

  public record PublicRule(String label, String description, String source) {}

  public record Panel(int setupStep, String mode, List<SettingRow> rows) {}

  public record SettingRow(
      Definition definition,
      JsonNode value,
      boolean isDefault,
      String decidedBy,
      OffsetDateTime decidedAt,
      String source) {
    public String text() {
      return value.isString() ? value.asString() : value.toString();
    }
  }
}
