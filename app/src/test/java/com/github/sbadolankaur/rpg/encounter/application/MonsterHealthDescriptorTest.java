package com.github.sbadolankaur.rpg.encounter.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import org.junit.jupiter.api.Test;

class MonsterHealthDescriptorTest {
  @Test
  void usesOneInclusiveThresholdAndIgnoresTemporaryHitPoints() {
    assertThat(MonsterHealthDescriptor.visible(CombatHealth.of(4, 7, 0), false, true))
        .isEqualTo(MonsterHealthDescriptor.STEADY);
    assertThat(MonsterHealthDescriptor.visible(CombatHealth.of(3, 7, 20), false, true))
        .isEqualTo(MonsterHealthDescriptor.WOUNDED);
    assertThat(MonsterHealthDescriptor.visible(CombatHealth.of(10, 20, 0), false, true))
        .isEqualTo(MonsterHealthDescriptor.WOUNDED);
    assertThat(MonsterHealthDescriptor.visible(CombatHealth.of(11, 20, 0), false, true))
        .isEqualTo(MonsterHealthDescriptor.STEADY);
    assertThat(MonsterHealthDescriptor.visible(CombatHealth.of(1, 22, 0), false, true))
        .isEqualTo(MonsterHealthDescriptor.WOUNDED);
  }

  @Test
  void distinguishesPendingRegenerationKnockoutAndConfirmedDeath() {
    var stable = new CombatHealth(0, 84, 0, State.STABLE, 0, 0);
    var dead = new CombatHealth(0, 84, 0, State.DEAD, 0, 3);
    assertThat(MonsterHealthDescriptor.visible(CombatHealth.of(0, 84, 0), false, true))
        .isEqualTo(MonsterHealthDescriptor.UNCONSCIOUS);
    assertThat(MonsterHealthDescriptor.visible(CombatHealth.of(12, 84, 0), true, true))
        .isEqualTo(MonsterHealthDescriptor.UNCONSCIOUS);
    assertThat(MonsterHealthDescriptor.visible(stable, false, true).portraitState)
        .isEqualTo("down");
    assertThat(MonsterHealthDescriptor.visible(dead, true, true).portraitState).isEqualTo("dead");
    assertThat(MonsterHealthDescriptor.visible(dead, true, false)).isNull();
  }
}
