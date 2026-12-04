package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.character.application.CharacterSheets;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.content.ContentExpression;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.dice.RollResult;
import com.github.sbadolankaur.rpg.engine.hazard.HazardCheck;
import com.github.sbadolankaur.rpg.engine.hazard.HazardChecks;
import com.github.sbadolankaur.rpg.engine.hazard.HazardState;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class HazardInteractions {
  private HazardInteractions() {}

  public enum Operation {
    SEARCH,
    CONFIRM_PASSIVE,
    DISARM,
    DETECT_MAGIC,
    DISPEL_MAGIC,
    RESET
  }

  public record Check(
      UUID hazardId,
      UUID observerId,
      Operation operation,
      String skillKey,
      boolean magicTrap,
      Integer checkTotal) {
    public Check {
      if (hazardId == null) throw invalid("hazardId", "REQUIRED");
      if (operation == null) throw invalid("operation", "REQUIRED");
      if ((operation == Operation.SEARCH
              || operation == Operation.DISARM
              || operation == Operation.CONFIRM_PASSIVE)
          && observerId == null) throw invalid("observerId", "REQUIRED");
      if ((operation == Operation.DETECT_MAGIC || operation == Operation.DISPEL_MAGIC)
          && !magicTrap) throw invalid("magicTrap", "REQUIRED");
      if (operation == Operation.DISPEL_MAGIC && checkTotal == null)
        throw invalid("checkTotal", "REQUIRED");
      if (operation != Operation.DISPEL_MAGIC && checkTotal != null)
        throw invalid("checkTotal", "INCORRECT");
      if (checkTotal != null && (checkTotal < -30 || checkTotal > 100))
        throw invalid("checkTotal", "OUT_OF_RANGE");
    }
  }

  static void resolve(Context context, Check request) {
    if (context.table.phase() != Phase.ACTIVE) throw new CampaignException(Code.NOT_YOUR_TURN);
    var before = context.activeHazard(request.hazardId());
    var fields =
        context
            .content
            .find("hazard", before.definitionKey())
            .orElseThrow(() -> invalid("hazardId", "INCORRECT"))
            .fields();
    var after = before;
    var result = new LinkedHashMap<String, Object>();
    result.put("hazardId", before.id());
    result.put("operation", request.operation());
    var outcome = HazardChecks.Outcome.NOT_NEEDED;
    if (request.operation() == Operation.DETECT_MAGIC) {
      after = HazardChecks.detectMagic(before, request.magicTrap());
      if (!after.equals(before)) outcome = HazardChecks.Outcome.SUCCESS;
    } else if (request.operation() == Operation.RESET) {
      after = before.reset(false);
      if (!after.equals(before)) {
        if (fields.containsKey("move")) MovingTraps.stopIfRunning(context, before.id());
        outcome = HazardChecks.Outcome.SUCCESS;
      }
    } else {
      boolean disabling =
          request.operation() == Operation.DISARM || request.operation() == Operation.DISPEL_MAGIC;
      var check = check(fields, disabling ? "disabling" : "detection");
      if (check == null) throw invalid("operation", "INCORRECT");
      result.put("dc", check.dc());
      boolean relevant =
          disabling ? before.state().canFire() : before.state() == HazardState.HIDDEN;
      if (relevant) {
        boolean success;
        if (request.operation() == Operation.DISPEL_MAGIC) {
          success = request.checkTotal() >= check.dc();
          result.put("total", request.checkTotal());
        } else {
          var observer = CombatActions.target(context, request.observerId());
          if (request.operation() == Operation.CONFIRM_PASSIVE) {
            var mode =
                CombatActions.checkSources(context, observer, "perception", Ability.WIS).mode();
            int total =
                10
                    + observer.passivePerceptionBonus()
                    + (mode == RollMode.DISADVANTAGE ? -5 : mode == RollMode.ADVANTAGE ? 5 : 0);
            result.put("total", total);
            success = total >= check.dc();
          } else {
            String name = request.skillKey() == null ? check.check() : request.skillKey();
            boolean allowed =
                name.equals(check.check())
                    || request.magicTrap() && name.equals(HazardChecks.ARCANA)
                    || !disabling
                        && List.of("investigation", HazardChecks.PERCEPTION).contains(name);
            if (!allowed) throw invalid("skillKey", "INCORRECT");
            var ability = CharacterSheets.abilityForSkill(name);
            String skill = name;
            if (ability == null) {
              ability = Ability.valueOf(name.toUpperCase(Locale.ROOT));
              skill = null;
            }
            var roll =
                new CombatActions.Check(
                    null,
                    List.of(request.observerId()),
                    ability,
                    skill,
                    check.dc(),
                    false,
                    Map.of(),
                    null,
                    null,
                    false,
                    false,
                    false,
                    null);
            var resolved = CombatActions.resolveCheck(context, roll, true).getFirst();
            if (resolved.get("roll") instanceof RollResult value)
              result.put("total", value.total());
            success = Boolean.TRUE.equals(resolved.get("success"));
          }
        }
        if (success) after = disabling ? before.disable() : before.detect();
        outcome = success ? HazardChecks.Outcome.SUCCESS : HazardChecks.Outcome.FAILURE;
      }
    }
    if (!before.equals(after)) context.changeHazard(before, after);
    result.put("outcome", outcome);
    result.put("state", after.state());
    context.dm("HazardChecked", result);
    context.result("hazardCheck", result);
  }

  static HazardCheck check(Map<?, ?> fields, String name) {
    var authored = object(fields.get(name));
    if (authored.isEmpty()) return null;
    var formula = ContentExpression.parse(text(authored, "dc"), Map.of());
    int dc =
        Math.toIntExact(
            (Long)
                formula.evaluate(
                    Map.of(),
                    bound -> {
                      throw new IllegalStateException("A hazard DC does not roll");
                    }));
    return new HazardCheck(text(authored, "check"), dc);
  }
}
