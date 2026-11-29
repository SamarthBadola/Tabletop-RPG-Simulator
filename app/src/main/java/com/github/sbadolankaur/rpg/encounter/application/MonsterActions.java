package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.invalid;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.dice.CriticalDiceMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.D20Test;
import com.github.sbadolankaur.rpg.engine.monster.HookedDamage;
import com.github.sbadolankaur.rpg.engine.monster.Regeneration;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * A monster action that makes creatures roll a saving throw, such as a breath weapon. The damage is
 * rolled once for everyone, each target rolls its own save, and a success takes half or none as the
 * action says. An action with a recharge is spent when used and waits for the turn-start roll.
 */
public final class MonsterActions {
  private MonsterActions() {}

  /** The monster, the name of its action and the creatures that must save. */
  public record Use(UUID actor, String action, List<UUID> targets) {
    public Use {
      targets = targets == null ? List.of() : List.copyOf(targets);
    }
  }

  static List<Map<String, Object>> resolve(Context context, Use form) {
    if (form.action() == null
        || form.targets().isEmpty()
        || form.targets().size() > 30
        || new java.util.HashSet<>(form.targets()).size() != form.targets().size()
        || form.targets().contains(form.actor())) throw invalid();
    var actor = context.canAct(form.actor());
    if (actor.entry().monster() == null) throw invalid();
    var definition =
        context
            .content
            .find("monster", actor.entry().monster())
            .orElseThrow(EncounterCommands::invalid)
            .fields();
    Map<?, ?> action = find(definition, form.action());
    if (action == null || !(action.get("save") instanceof Map<?, ?> save)) throw invalid();
    var abilityKey = String.valueOf(save.get("ability")).toUpperCase(Locale.ROOT);
    Ability ability = Ability.valueOf(abilityKey);
    int dc = Integer.parseInt(String.valueOf(save.get("dc")));
    boolean half = "half".equals(save.get("onSuccess"));
    boolean recharges = action.get("recharge") instanceof Map<?, ?>;
    if (recharges && actor.entry().rechargeSpent().contains(form.action()))
      throw new com.github.sbadolankaur.rpg.campaign.application.CampaignException(
          com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code.NO_ACTIONS_LEFT);

    var targets = new ArrayList<Creature>();
    for (UUID id : form.targets()) targets.add(CombatActions.target(context, id));
    CombatActions.spend(context, TurnBudget::action);
    if (recharges) MonsterHooks.spendRecharge(context, form.actor(), form.action());

    var decisions = new ArrayList<String>();
    decisions.add("autoOutcomeOnNat20Checks");
    if (targets.stream().anyMatch(subject -> subject.vitals().inspiration() != null))
      decisions.add("rollDecisionInfo");
    boolean zeroWithTemp =
        targets.stream()
            .anyMatch(
                subject ->
                    subject.vitals().health().current() == 0
                        && subject.vitals().health().temporary() > 0);
    if (zeroWithTemp) decisions.add("temporaryHpAbsorbsDeathSaveFailure");
    if (targets.stream()
        .anyMatch(
            subject ->
                CombatConditions.forcedSaveFailure(subject.conditions(), ability)
                    && MonsterHooks.hasLegendaryResistance(context, subject)))
      decisions.add("legendaryResistanceOverridesAutoFail");
    context.preflight(decisions);
    var naturalMode =
        D20Test.NaturalMode.valueOf(context.setting("autoOutcomeOnNat20Checks", String.class));
    boolean absorb =
        zeroWithTemp && context.setting("temporaryHpAbsorbsDeathSaveFailure", Boolean.class);

    var rolled = new LinkedHashMap<String, Integer>();
    if (action.get("effects") instanceof List<?> effects) {
      for (var effect : effects) {
        if (effect instanceof Map<?, ?> fields
            && "damage".equals(fields.get("type"))
            && fields.get("roll") instanceof String notation
            && fields.get("damageType") instanceof String type) {
          var roll =
              CombatRolls.damage(
                  CombatRolls.weaponDamage(form.action(), form.action(), notation),
                  false,
                  CriticalDiceMode.ROLL_AGAIN_ADD,
                  context.random());
          context.dice(form.action(), form.actor(), roll);
          rolled.merge(type, roll.total(), Math::addExact);
        }
      }
    }
    context.dm(
        "MonsterActionUsed",
        Map.of("combatantId", form.actor(), "action", form.action(), "dc", dc));

    var outcomes = new ArrayList<Map<String, Object>>();
    for (var subject : targets) {
      var id = subject.entry().id();
      Map<String, Object> outcome = new LinkedHashMap<>();
      outcome.put("combatantId", id);
      boolean success;
      if (CombatConditions.forcedSaveFailure(subject.conditions(), ability)) {
        success = false;
        outcome.put("automaticFailure", true);
      } else {
        var sources = CombatActions.saveSources(context, subject, ability);
        var roll =
            CombatRolls.coveredSave(
                subject.saves().get(ability), Cover.NONE, sources.mode(), context.random());
        context.dice("Saving throw", id, roll);
        Boolean passed =
            D20Test.resolve(roll, dc, D20Test.Kind.SAVING_THROW, naturalMode).success();
        roll = CombatFeatures.inspireRoll(context, subject, roll, Point.AFTER_SAVE_ROLL, passed);
        success =
            Boolean.TRUE.equals(
                D20Test.resolve(roll, dc, D20Test.Kind.SAVING_THROW, naturalMode).success());
        outcome.put("roll", roll);
      }
      if (!success
          && MonsterHooks.legendaryResistance(
              context, subject, outcome.containsKey("automaticFailure"))) {
        success = true;
        outcome.put("legendaryResistance", true);
      }
      outcome.put("success", success);
      if (!rolled.isEmpty() && !(success && !half)) {
        outcome.put(
            "damage", damage(context, subject, rolled, success && half, absorb, naturalMode));
      }
      outcomes.add(outcome);
    }
    context.result("outcomes", outcomes);
    context.result("actorId", form.actor());
    context.result("action", "monster-action");
    return List.copyOf(outcomes);
  }

  private static Map<?, ?> find(Map<String, ?> definition, String name) {
    if (definition.get("actions") instanceof List<?> actions) {
      for (var action : actions) {
        if (action instanceof Map<?, ?> fields && name.equals(fields.get("name"))) return fields;
      }
    }
    return null;
  }

  private static Map<String, Integer> damage(
      Context context,
      Creature subject,
      Map<String, Integer> rolled,
      boolean halve,
      boolean absorb,
      D20Test.NaturalMode naturalMode) {
    var id = subject.entry().id();
    var applied = new LinkedHashMap<String, Integer>();
    int total = 0;
    for (var part : rolled.entrySet()) {
      String type = part.getKey();
      boolean resistant =
          CombatActions.defense(subject, "resistance", type, false)
              || subject.conditions().contains("srd-5.1:petrified");
      int amount =
          CombatHealth.damageAmount(
              part.getValue(),
              0,
              halve,
              resistant,
              CombatActions.defense(subject, "vulnerability", type, false),
              CombatActions.defense(subject, "immunity", type, false));
      applied.put(type, amount);
      total = Math.addExact(total, amount);
    }
    var plain = subject.vitals().health().damage(total, false, subject.deathMode(), false, absorb);
    var hook =
        HookedDamage.resolve(
            subject.vitals().health(),
            plain,
            subject.deathMode(),
            applied,
            false,
            false,
            MonsterHooks.defender(context, subject),
            new Regeneration.State(
                subject.entry().dyingByTrait(), subject.entry().regenSuppressed()),
            (ability, dc) ->
                CombatActions.hookSave(context, context.creature(id), ability, dc, naturalMode));
    var after = hook.damage();
    context.health(context.creature(id), after.health());
    MonsterHooks.writeMarks(context, id, hook);
    if (total > 0 && subject.conditions().contains("srd-5.1:turned"))
      CombatEffects.remove(context, context.creature(id), "srd-5.1:turned", null);
    context.dm(
        total > 0 ? "DamageTaken" : "DamageBlocked",
        Map.of(
            "targetId",
            id,
            "magical",
            false,
            "damage",
            applied,
            "absorbed",
            after.absorbed(),
            "hitPointsLost",
            after.hitPointsLost(),
            "state",
            after.health().state()));
    if (after.hitPointsLost() > 0)
      context.dm("HitPointsLost", Map.of("targetId", id, "amount", after.hitPointsLost()));
    if (subject.owner() != null)
      context.tell(
          "OwnHitPointsChanged",
          subject.owner(),
          subject.name() + " now has " + after.health().current() + " hit points.");
    return applied;
  }
}
