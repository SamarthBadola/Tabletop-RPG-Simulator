package com.github.sbadolankaur.rpg.engine.spell;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-79: Life Drain reductions add up and kill at zero. */
class SpellHealthReductionTest {
  private static final UUID SOURCE = UUID.fromString("00000000-0000-7000-8000-000000000001");

  private static ConditionInstance drain(int amount) {
    return new ConditionInstance(
        SpellHealth.HP_MAX_REDUCTION + amount,
        SOURCE,
        new ConditionInstance.End(DurationKind.UNTIL_LONG_REST, null, null, null));
  }

  @Test
  void reductionsStackAndLowerTheMaximum() {
    var effects = List.of(drain(5), drain(7));
    assertThat(SpellHealth.reduction(effects)).isEqualTo(12);
    assertThat(SpellHealth.maximum(45, 0, effects)).isEqualTo(33);
  }

  @Test
  void aMaximumReducedToZeroKills() {
    assertThat(SpellHealth.reducedToZero(10, List.of(drain(6)))).isFalse();
    assertThat(SpellHealth.reducedToZero(10, List.of(drain(6), drain(4)))).isTrue();
    assertThat(SpellHealth.maximum(10, 0, List.of(drain(6), drain(6)))).isEqualTo(1);
  }
}
