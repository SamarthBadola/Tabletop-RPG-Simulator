package com.github.sbadolankaur.rpg.engine.monster;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.monster.MonsterSpawner.HitPointMethod;
import org.junit.jupiter.api.Test;

class MonsterSpawnerTest {
  @Test
  void aNonpositiveRollBecomesOneButTheAuditKeepsTheActualRoll() {
    var hitPoints = MonsterSpawner.hitPoints(2, "1d8-2", HitPointMethod.ROLLED, bound -> 0);
    assertThat(hitPoints.maximum()).isOne();
    assertThat(hitPoints.roll().total()).isEqualTo(-1);
  }
}
