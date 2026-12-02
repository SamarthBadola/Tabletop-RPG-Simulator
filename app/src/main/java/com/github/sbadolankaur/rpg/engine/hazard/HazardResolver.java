package com.github.sbadolankaur.rpg.engine.hazard;

import com.github.sbadolankaur.rpg.engine.fall.DmEnteredFallDistance;
import com.github.sbadolankaur.rpg.engine.fall.Fall;
import com.github.sbadolankaur.rpg.engine.fall.FallRequest;
import com.github.sbadolankaur.rpg.engine.fall.FallRules;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs the effects of one firing in the order of the data (RS-ENV-048). A damage effect is rolled
 * once for everyone it reaches, and each creature makes its own saving throw. A pit's fall and its
 * own damage are separate effects, so they are rolled and shown separately (RS-ENV-042).
 */
public final class HazardResolver {
  private static final DmEnteredFallDistance DISTANCES = new DmEnteredFallDistance();

  private HazardResolver() {}

  /** A creature and how much of the effects reaches it: all of it, or half of the damage. */
  private record Share(UUID creature, boolean half, boolean critical) {}

  /**
   * @param targets the creatures in the area, in a stable order
   * @param fallIds the source of fall ids (the engine never makes up an id)
   * @param cause what started a fall that this firing begins, such as the hazard key
   */
  public static List<HazardOutcome> resolve(
      HazardDefinition definition,
      List<UUID> targets,
      HazardRolls rolls,
      Supplier<UUID> fallIds,
      String cause) {
    var outcomes = new ArrayList<HazardOutcome>();
    resolve(definition, targets, rolls, fallIds, cause, outcomes::add);
    return List.copyOf(outcomes);
  }

  public static void resolve(
      HazardDefinition definition,
      List<UUID> targets,
      HazardRolls rolls,
      Supplier<UUID> fallIds,
      String cause,
      Consumer<HazardOutcome> apply) {
    resolve(
        definition,
        targets,
        rolls,
        fallIds,
        cause,
        apply,
        falls -> falls.forEach(fall -> apply.accept(new HazardOutcome.FallBegan(fall))));
  }

  /** One start_fall effect can begin several falls before their first reaction window opens. */
  public static void resolve(
      HazardDefinition definition,
      List<UUID> targets,
      HazardRolls rolls,
      Supplier<UUID> fallIds,
      String cause,
      Consumer<HazardOutcome> apply,
      Consumer<List<Fall>> beginFalls) {
    var shares = targets.stream().map(target -> new Share(target, false, false)).toList();
    run(definition.effects(), shares, rolls, fallIds, cause, apply, beginFalls);
  }

  private static void run(
      List<HazardEffect> effects,
      List<Share> shares,
      HazardRolls rolls,
      Supplier<UUID> fallIds,
      String cause,
      Consumer<HazardOutcome> outcomes,
      Consumer<List<Fall>> beginFalls) {
    for (var effect : effects) {
      switch (effect) {
        case HazardEffect.Damage damage -> damage(damage, shares, rolls, outcomes);
        case HazardEffect.StartFall fall -> beginFalls.accept(falls(fall, shares, fallIds, cause));
        case HazardEffect.Condition condition ->
            shares.stream()
                .filter(share -> !share.half())
                .forEach(
                    share ->
                        outcomes.accept(
                            new HazardOutcome.ConditionApplied(
                                share.creature(), condition.condition(),
                                condition.clockAmount(), condition.clockUnitSeconds())));
        case HazardEffect.Attack attack -> {
          var targets =
              shares.stream().filter(share -> !share.half()).map(Share::creature).toList();
          for (int i = 0; !targets.isEmpty() && i < attack.count(); i++) {
            UUID target = rolls.chooseTarget(targets);
            var hit = rolls.attack(target, attack.bonus());
            outcomes.accept(new HazardOutcome.AttackAttempt(target, hit.hit(), hit.critical()));
            if (hit.hit()) {
              run(
                  attack.onHit(),
                  List.of(new Share(target, false, hit.critical())),
                  rolls,
                  fallIds,
                  cause,
                  outcomes,
                  beginFalls);
            }
          }
        }
        case HazardEffect.Save save -> {
          var reached = new ArrayList<Share>();
          for (var share : shares) {
            if (!rolls.canSave(share.creature())) continue;
            boolean success = rolls.saveSucceeds(share.creature(), save.ability(), save.dc());
            outcomes.accept(
                new HazardOutcome.SaveRolled(share.creature(), save.ability(), save.dc(), success));
            if (!success) {
              reached.add(new Share(share.creature(), share.half(), false));
            } else if (save.onSuccess() == HazardEffect.OnSuccess.HALF) {
              reached.add(new Share(share.creature(), true, false));
            }
          }
          run(save.effects(), reached, rolls, fallIds, cause, outcomes, beginFalls);
        }
      }
    }
  }

  private static void damage(
      HazardEffect.Damage damage,
      List<Share> shares,
      HazardRolls rolls,
      Consumer<HazardOutcome> outcomes) {
    if (shares.isEmpty()) return;
    int rolled = rolls.rollDamage(damage.roll(), damage.damageType(), shares.getFirst().critical());
    for (var share : shares) {
      int amount = share.half() ? rolled / 2 : rolled;
      outcomes.accept(
          new HazardOutcome.DamageDealt(
              share.creature(), damage.damageType(), rolled, amount, share.half()));
    }
  }

  private static List<Fall> falls(
      HazardEffect.StartFall start, List<Share> shares, Supplier<UUID> fallIds, String cause) {
    return shares.stream()
        .filter(share -> !share.half())
        .map(
            share -> {
              int feet =
                  FallRules.roundedDistance(
                      DISTANCES, new FallRequest(share.creature(), start.distanceFeet()));
              return Fall.pending(fallIds.get(), share.creature(), feet, cause, null);
            })
        .toList();
  }
}
