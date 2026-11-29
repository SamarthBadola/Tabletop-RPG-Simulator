package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.Caster;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.spell.SlotPool;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A monster's Spellcasting (RS-MON-011): Part E casting with the numbers on the stat block and the
 * monster's own slots, which it spends from its combatant state and which return on a long rest.
 */
final class MonsterSpellcasting {
  static final String SLOT_PREFIX = "slot:";

  private MonsterSpellcasting() {}

  static Caster profile(Context context, Creature creature, SpellDefinition spell) {
    var effects = MonsterTraits.effects(context, creature.entry(), "spellcasting");
    for (var effect : effects) {
      if (!(effect.get("spells") instanceof List<?> spells) || !spells.contains(spell.key()))
        continue;
      var limits = new HashMap<Integer, Integer>();
      object(effect.get("slots"))
          .forEach(
              (level, count) ->
                  limits.put(Integer.parseInt("" + level), ((Number) count).intValue()));
      var challenge = object(MonsterTraits.definition(context, creature.entry()).get("challenge"));
      int modifier =
          creature
              .abilities()
              .get(Ability.valueOf(text(effect, "ability").toUpperCase(Locale.ROOT)));
      return new Caster(
          "monster",
          new SlotPool(limits, spent(creature.entry())),
          number(effect, "level"),
          modifier,
          number(challenge, "proficiencyBonus"));
    }
    return null;
  }

  static Map<Integer, Integer> spent(Entry entry) {
    var used = new HashMap<Integer, Integer>();
    entry
        .state()
        .spent()
        .forEach(
            (key, count) -> {
              if (key.startsWith(SLOT_PREFIX))
                used.put(Integer.parseInt(key.substring(SLOT_PREFIX.length())), count);
            });
    return used;
  }

  static Entry withSlot(Entry entry, int level, int used) {
    return entry.state(entry.state().spent(SLOT_PREFIX + level, used));
  }
}
