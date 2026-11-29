package com.github.sbadolankaur.rpg.encounter.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SpellMaterialsTest {
  private static final String DIAMOND = "test:diamond";
  private static final UUID STACK = new UUID(0, 1);

  @Test
  void suppliedStackMustBeCarriedAllowedValuableEnoughAndNonempty() {
    var priced = spell(300L);
    for (var inventory :
        List.of(
            List.<Item>of(),
            List.of(new Item(STACK, "test:pearl", 1, null)),
            List.of(new Item(STACK, DIAMOND, 0, null)))) {
      assertThatThrownBy(() -> SpellMaterials.select(items(300L), inventory, priced, STACK))
          .isInstanceOfSatisfying(
              CampaignException.class,
              failure ->
                  assertThat(failure.fields())
                      .containsExactly(new FieldError("materialItemId", "INCORRECT")));
    }
    var diamond = new Item(STACK, DIAMOND, 1, null);
    assertThatThrownBy(() -> SpellMaterials.select(items(299L), List.of(diamond), priced, STACK))
        .isInstanceOfSatisfying(
            CampaignException.class,
            failure ->
                assertThat(failure.fields())
                    .containsExactly(new FieldError("materialItemId", "INCORRECT")));
    assertThat(SpellMaterials.select(items(300L), List.of(diamond), priced, STACK).item())
        .isEqualTo(diamond);
    assertThat(SpellMaterials.select(items(300L), List.of(diamond), priced, null).untracked())
        .isTrue();
    assertThatThrownBy(() -> SpellMaterials.select(items(300L), List.of(diamond), spell(0L), STACK))
        .isInstanceOfSatisfying(
            CampaignException.class,
            failure ->
                assertThat(failure.fields())
                    .containsExactly(new FieldError("materialItemId", "INCORRECT")));
  }

  private static SpellDefinition spell(long cost) {
    return new SpellDefinition(
        new Definition(
            "test",
            "spell",
            "test:spell",
            "Test",
            "hash",
            null,
            Map.of(
                "components",
                Map.of(
                    "material",
                    Map.of("cost", cost, "itemKeys", List.of(DIAMOND), "consumed", true)))));
  }

  private static ContentSet items(long price) {
    var item =
        new Definition("test", "item", DIAMOND, "Diamond", "hash", null, Map.of("cost", price));
    return new ContentSet(List.of(), Map.of(new ContentSet.Key("item", DIAMOND), item), List.of());
  }
}
