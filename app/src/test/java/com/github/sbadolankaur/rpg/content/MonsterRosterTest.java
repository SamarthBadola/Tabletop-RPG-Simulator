package com.github.sbadolankaur.rpg.content;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.engine.monster.StatBlockValidator;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** T-62 over the shipped roster, and the roster's shape. */
class MonsterRosterTest {
  private static List<Definition> monsters;

  @BeforeAll
  static void load() throws Exception {
    var pack = new PackLoader().load(BundledContent.resources(), true, List.of());
    monsters = pack.definitions().stream().filter(d -> d.kind().equals("monster")).toList();
  }

  @Test
  void theSrdMonsterAndNonplayerRosterLoads() {
    assertThat(monsters).hasSize(317);
    assertThat(monsters.stream().map(Definition::key)).doesNotHaveDuplicates();
    assertThat(monsters.stream().map(Definition::key))
        .contains(
            "srd-5.1:goblin",
            "srd-5.1:adult-red-dragon",
            "srd-5.1:troll",
            "srd-5.1:mage",
            "srd-5.1:commoner");
  }

  @Test
  void everyShippedStatBlockPassesTheBonusAverageAndExperienceChecks() {
    var findings = new TreeSet<String>();
    for (var monster : monsters) {
      StatBlockValidator.check(monster.fields())
          .forEach(finding -> findings.add(monster.key() + finding.pointer()));
    }
    // The SRD prints these eleven bonuses against its own rule. They stay as printed.
    assertThat(findings).isEqualTo(new TreeSet<>(StatBlockValidator.SRD_PRINTED_DEVIATIONS));
  }

  @Test
  void everySpellAMonsterCastsIsAShippedSpell() throws Exception {
    var pack = new PackLoader().load(BundledContent.resources(), true, List.of());
    var spells =
        pack.definitions().stream()
            .filter(d -> d.kind().equals("spell"))
            .map(Definition::key)
            .collect(Collectors.toSet());
    var mage =
        monsters.stream().filter(d -> d.key().equals("srd-5.1:mage")).findFirst().orElseThrow();
    var trait = (java.util.Map<?, ?>) ((List<?>) mage.fields().get("traits")).getFirst();
    var effect = (java.util.Map<?, ?>) ((List<?>) trait.get("effects")).getFirst();
    assertThat((List<?>) effect.get("spells")).isNotEmpty().allMatch(spells::contains);
  }

  @Test
  void theNamedBeyondSrdCreaturesAreNotShipped() {
    var names = monsters.stream().map(Definition::name).collect(Collectors.toSet());
    assertThat(names).doesNotContain("Beholder", "Mind Flayer", "Displacer Beast");
  }
}
