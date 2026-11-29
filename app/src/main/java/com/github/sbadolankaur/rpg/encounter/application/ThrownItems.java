package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.AttackOption;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.DamageDice;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ThrownItems {
  static final String FIRE_PREFIX = "equipment:ongoing:";
  private static final int THROW_FEET = 20;

  private ThrownItems() {}

  static Map<?, ?> throwRule(Map<?, ?> fields) {
    return object(object(fields.get("activation")).get("throwOnUse"));
  }

  static void use(
      Context context, Creature actor, CombatActions.ObjectUse form, Item item, Map<?, ?> rule) {
    if (form.targetId() == null) throw CombatSpellcasting.invalid("targetId", "REQUIRED");
    if (Boolean.TRUE.equals(form.hasteAction()))
      throw CombatSpellcasting.invalid("hasteAction", "INCORRECT");
    if (Boolean.TRUE.equals(form.bonusAction()))
      throw CombatSpellcasting.invalid("bonusAction", "INCORRECT");
    int distance = form.distanceFeet() == null ? THROW_FEET : form.distanceFeet();
    if (distance < 0 || distance > THROW_FEET)
      throw CombatSpellcasting.invalid("distanceFeet", "OUT_OF_RANGE");
    Creature target = CombatActions.target(context, form.targetId());
    var definition = context.content.find("item", item.key()).orElseThrow();
    List<DamageDice> damage =
        number(rule, "extinguishDc") > 0
                || rule.get("creatureTypes") instanceof List<?> types
                    && !types.contains(context.creatureType(target))
            ? List.of()
            : List.of(new DamageDice(text(rule, "amount"), text(rule, "damageType")));
    var attack =
        new CombatActions.Attack(
            form.actor(),
            form.targetId(),
            item.key(),
            distance,
            Cover.NONE,
            RollMode.NORMAL,
            false,
            false,
            false,
            false,
            false,
            false,
            List.of(),
            null,
            null,
            null);
    var option =
        new AttackOption(
            item.key(),
            definition.name(),
            actor.abilities().get(Ability.DEX),
            20,
            true,
            THROW_FEET,
            THROW_FEET,
            false,
            false,
            false,
            damage);
    boolean hit = CombatActions.resolveItemThrow(context, attack, actor, option, item);
    if (hit && number(rule, "extinguishDc") > 0) {
      CombatEffects.add(
          context,
          context.creature(form.targetId()),
          new ConditionInstance(
              FIRE_PREFIX + item.key(),
              context.nextDamageInstance(),
              new ConditionInstance.End(DurationKind.UNTIL_DISPELLED, null, null, null)));
    }
  }

  static void atTurnStart(Context context, UUID actor) {
    for (var effect : burns(context.creature(actor))) {
      var rule = ruleFor(context, effect);
      int damage =
          CombatSpellcasting.formula(
              context, "Burning item", actor, text(rule, "amount"), Map.of());
      CombatSpellcasting.damage(context, actor, text(rule, "damageType"), damage);
    }
  }

  static void extinguish(Context context, Creature actor, CombatActions.ObjectUse form) {
    if (form.itemId() != null
        || form.itemKey() != null
        || form.targetId() != null
        || form.equipmentSlot() != null
        || Boolean.TRUE.equals(form.bonusAction())
        || Boolean.TRUE.equals(form.hasteAction()))
      throw CombatSpellcasting.invalid("extinguish", "INCORRECT");
    var effect =
        burns(actor).stream()
            .findFirst()
            .orElseThrow(() -> CombatSpellcasting.invalid("extinguish", "INCORRECT"));
    CombatActions.spend(context, TurnBudget::action);
    var check =
        new CombatActions.Check(
            form.actor(),
            List.of(form.actor()),
            Ability.DEX,
            null,
            number(ruleFor(context, effect), "extinguishDc"),
            false,
            Map.of(),
            null,
            null,
            false,
            false,
            false,
            null);
    boolean success =
        Boolean.TRUE.equals(CombatActions.resolveCheck(context, check).getFirst().get("success"));
    if (success)
      CombatEffects.remove(context, context.creature(form.actor()), effect.key(), effect.source());
    context.dm("ItemFireExtinguished", Map.of("combatantId", form.actor(), "success", success));
  }

  private static List<ConditionInstance> burns(Creature creature) {
    return creature.vitals().effects().stream()
        .filter(effect -> effect.key().startsWith(FIRE_PREFIX))
        .toList();
  }

  private static Map<?, ?> ruleFor(Context context, ConditionInstance effect) {
    return context
        .content
        .find("item", effect.key().substring(FIRE_PREFIX.length()))
        .map(definition -> throwRule(definition.fields()))
        .orElseThrow();
  }
}
