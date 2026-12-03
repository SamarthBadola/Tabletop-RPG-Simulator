package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Tactics;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.monster.MonsterSpawner;
import com.github.sbadolankaur.rpg.engine.monster.MonsterSpawner.HitPointMethod;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Creatures that a spell creates (RS-MON-037 to RS-MON-041): each has its own hit points, a group
 * made at once rolls initiative once, and none counts for experience points.
 */
final class MonsterSpawns {
  private MonsterSpawns() {}

  /**
   * The create_creature effect of a spell: the chosen monster, how many and who decides for them.
   */
  static void create(
      Context context,
      CombatSpellcasting.Cast request,
      SpellDefinition spell,
      int slot,
      Map<?, ?> effect) {
    var allowed = ((List<?>) effect.get("monsters")).stream().map(String::valueOf).toList();
    String chosen = request.creatureKey();
    if (chosen == null && allowed.size() == 1) chosen = allowed.getFirst();
    if (chosen == null || !allowed.contains(chosen))
      throw CombatSpellcasting.invalid("creatureKey", "INCORRECT");
    int count =
        (effect.containsKey("count") ? number(effect, "count") : 1)
            + (effect.containsKey("extraPerSlot") ? number(effect, "extraPerSlot") : 0)
                * Math.max(0, slot - spell.level());
    UUID controller =
        "caster".equals(effect.get("controller"))
            ? context.creature(request.actor()).owner()
            : null;
    boolean vanishes = Boolean.TRUE.equals(effect.get("vanishesAtZero"));
    long controlUntil =
        effect.containsKey("controlSeconds")
            ? Math.addExact(context.seconds, number(effect, "controlSeconds"))
            : 0;
    if (vanishes && controller != null && !context.scene) replaceFamiliar(context, controller);
    if (context.scene)
      context.queueCreatures(
          chosen, count, controller, new Tie(vanishes, null, controlUntil), spell.key());
    else
      spawn(
          context,
          chosen,
          count,
          controller,
          new Tie(
              vanishes, spell.concentration() ? context.spellEffectSource() : null, controlUntil));
  }

  /**
   * What ties a created creature to the spell that made it (RS-MON-040): it vanishes at 0 hit
   * points, it is removed when the concentration of the spell ends, and its controller obeys only
   * until the game clock reaches controlUntil.
   */
  record Tie(boolean vanishes, UUID bound, long controlUntil) {
    static final Tie NONE = new Tie(false, null, 0);
  }

  private static EncounterState.MonsterState tied(
      EncounterState.MonsterState state, UUID controller, Tie tie, Context context) {
    if (tie.vanishes()) state = state.spent(MonsterTraits.VANISHES, 1);
    if (tie.bound() != null) state = state.spent(MonsterTraits.BOUND + tie.bound(), 1);
    if (tie.controlUntil() > 0) {
      if (context.seconds >= tie.controlUntil()) state = state.created(true, null);
      else
        state =
            state.spent(
                MonsterTraits.CONTROL_UNTIL, (int) Math.min(Integer.MAX_VALUE, tie.controlUntil()));
    }
    return state;
  }

  /** One familiar at a time: casting again makes the caster's familiar take the new form. */
  private static void replaceFamiliar(Context context, UUID controller) {
    for (var entry : List.copyOf(context.entries.values()))
      if (controller.equals(entry.state().controller())
          && entry.state().spent(MonsterTraits.VANISHES) > 0
          && entry.present()) MonsterTraits.vanish(context, entry.id());
  }

  static List<UUID> spawn(Context context, String key, int count, UUID controller) {
    return spawn(context, key, count, controller, Tie.NONE);
  }

  static List<UUID> spawn(Context context, String key, int count, UUID controller, Tie tie) {
    return spawn(context, key, count, controller, tie, null);
  }

  static List<UUID> spawn(
      Context context, String key, int count, UUID controller, Tie tie, UUID queuedId) {
    var fields =
        context
            .content
            .find("monster", key)
            .orElseThrow(() -> new CampaignException(Code.PACK_NOT_ENABLED))
            .fields();
    var hp = object(fields.get("hp"));
    var method = HitPointMethod.valueOf(context.setting("monsterHp", String.class));
    boolean active = context.table.phase() == Phase.ACTIVE;
    Integer shared = null;
    var added = new ArrayList<UUID>();
    for (int i = 0; i < count; i++) {
      UUID id = queuedId == null ? ServerIds.at(Instant.now()) : ServerIds.child(queuedId, i);
      var starting =
          MonsterSpawner.hitPoints(
              number(hp, "average"), text(hp, "dice"), method, context.random());
      if (starting.roll() != null) context.dice("Monster hit points", id, starting.roll());
      int ordinal = context.entries.values().stream().mapToInt(Entry::ordinal).max().orElse(0) + 1;
      var npc =
          new Vitals(CombatHealth.of(starting.maximum(), starting.maximum(), 0), null, Set.of());
      var entry =
          new Entry(
              id,
              null,
              key,
              ordinal,
              null,
              null,
              Tactics.initial(active ? context.table.round() : 1, false, List.of()),
              npc,
              tied(
                  MonsterTraits.initial(fields).created(true, controller),
                  controller,
                  tie,
                  context));
      context.add(entry);
      if (active) {
        var creature = context.creature(id);
        int initiative =
            shared != null
                ? shared
                : Encounters.initiative(context, id, creature.initiative(), RollMode.NORMAL);
        shared = initiative;
        Encounters.assignInitiative(context, entry, initiative);
        Encounters.scheduleArrival(context, id, false);
      }
      added.add(id);
    }
    context.dm("CreaturesCreated", Map.of("monsterKey", key, "ids", added));
    return added;
  }
}
