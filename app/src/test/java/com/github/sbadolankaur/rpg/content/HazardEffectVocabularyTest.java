package com.github.sbadolankaur.rpg.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The `save` and `start_fall` effect types that hazards are built from (CS-VOC-001, CS-VOC-002).
 */
class HazardEffectVocabularyTest {
  private static final String HAZARD = "hazards/hazard.json";
  private final PackLoader loader = new PackLoader();

  private static Map<String, byte[]> withEffect(String replacement) throws Exception {
    var files =
        new HashMap<>(
            PackInput.readFolder(Path.of("src/test/resources/content-fixtures/sample-v1")));
    var hazard =
        (tools.jackson.databind.node.ObjectNode)
            PackJson.parse(new String(files.get(HAZARD), StandardCharsets.UTF_8));
    hazard.set("effects", PackJson.parse("[" + replacement + "]"));
    files.put(HAZARD, hazard.toString().getBytes(StandardCharsets.UTF_8));
    return files;
  }

  private void assertRejected(String replacement, String rule) throws Exception {
    var files = withEffect(replacement);
    assertThatThrownBy(() -> loader.load(files, true, List.of()))
        .isInstanceOfSatisfying(
            ContentInvalid.class,
            error -> {
              assertThat(error.findings()).extracting(ContentFinding::file).contains(HAZARD);
              if (rule != null) {
                assertThat(error.findings()).extracting(ContentFinding::rule).contains(rule);
              }
            });
  }

  @Test
  void movingHazardsUseARestrictedContactAction() throws Exception {
    String move =
        """
        {"initiative":-2,"speedFt":60,"sizeFt":10,
         "contact":{"save":{"ability":"dex","dc":"15","onSuccess":"none"},
                    "effects":[{"type":"damage","amount":"10d10","damageType":"bludgeoning"}]}}
        """;
    assertThatCode(() -> loader.load(withMove(move), true, List.of())).doesNotThrowAnyException();
    for (String invalid :
        List.of(
            move.replace("-2", "-2.5"),
            move.replace("60", "61"),
            move.replace("sizeFt\":10", "sizeFt\":0"),
            move.replace("\"initiative\":-2,", ""),
            move.replace("\"contact\":{", "\"contact\":{\"attack\":{},"),
            move.replace("\"contact\":{", "\"contact\":{\"cost\":1,"),
            move.replace("\"contact\":{", "\"contact\":{\"limit\":1,"),
            move.replace("\"contact\":{", "\"contact\":{\"recharge\":{},"),
            move.replace("\"contact\":{", "\"contact\":{\"attacks\":[],"),
            move.replace("\"contact\":{", "\"contact\":{\"replacements\":[],"),
            move.replace("\"contact\":{", "\"contact\":{\"name\":\"Contact\","),
            "{\"initiative\":8,\"speedFt\":60,\"sizeFt\":10,\"contact\":{}}")) {
      assertThatThrownBy(() -> loader.load(withMove(invalid), true, List.of()))
          .isInstanceOf(ContentInvalid.class);
    }
  }

  private static Map<String, byte[]> withMove(String move) throws Exception {
    var files = withEffect("{\"type\":\"start_fall\",\"distanceFeet\":10}");
    var hazard =
        (tools.jackson.databind.node.ObjectNode)
            PackJson.parse(new String(files.get(HAZARD), StandardCharsets.UTF_8));
    hazard.set("effects", PackJson.parse("[]"));
    hazard.set("move", PackJson.parse("{\"fixture\":1}"));
    files.put(
        HAZARD,
        hazard.toString().replace("{\"fixture\":1}", move).getBytes(StandardCharsets.UTF_8));
    return files;
  }

  @Test
  void theRegistryExportsBothEffectTypesWithTheirParameters() {
    var export = ContentVocabulary.export();
    assertThat(export).contains("\"effect-save\"");
    assertThat(export)
        .contains("\"required\" : [ \"type\", \"ability\", \"dc\", \"onSuccess\", \"effects\" ]");
    assertThat(export).contains("\"effect-start_fall\"");
    assertThat(export).contains("\"required\" : [ \"type\", \"distanceFeet\" ]");
  }

  @Test
  void aSaveThatGatesADamageAndAFallPassesTheRegistry() throws Exception {
    var files =
        withEffect(
            "{\"type\":\"save\",\"ability\":\"dex\",\"dc\":15,\"onSuccess\":\"half\","
                + "\"effects\":[{\"type\":\"damage\",\"amount\":\"1d6\",\"damageType\":\"piercing\"},"
                + "{\"type\":\"start_fall\",\"distanceFeet\":20}]}");
    assertThatCode(() -> loader.load(files, true, List.of())).doesNotThrowAnyException();
  }

  @Test
  void anEffectNestedInASaveIsCheckedLikeAnyOther() throws Exception {
    assertRejected(
        "{\"type\":\"save\",\"ability\":\"dex\",\"dc\":15,\"onSuccess\":\"none\","
            + "\"effects\":[{\"type\":\"burn\"}]}",
        "CS-VOC-004");
  }

  @Test
  void aSaveNeedsAnAbilityADcInRangeAndAtLeastOneEffect() throws Exception {
    assertRejected("{\"type\":\"save\",\"ability\":\"dex\"}", "CS-ENV-001");
    assertRejected(
        "{\"type\":\"save\",\"ability\":\"luck\",\"dc\":15,\"onSuccess\":\"none\","
            + "\"effects\":[{\"type\":\"start_fall\",\"distanceFeet\":10}]}",
        null);
    assertRejected(
        "{\"type\":\"save\",\"ability\":\"dex\",\"dc\":0,\"onSuccess\":\"none\","
            + "\"effects\":[{\"type\":\"start_fall\",\"distanceFeet\":10}]}",
        null);
    assertRejected(
        "{\"type\":\"save\",\"ability\":\"dex\",\"dc\":15,\"onSuccess\":\"none\",\"effects\":[]}",
        null);
    assertRejected(
        "{\"type\":\"save\",\"ability\":\"dex\",\"dc\":15,\"onSuccess\":\"all\","
            + "\"effects\":[{\"type\":\"start_fall\",\"distanceFeet\":10}]}",
        null);
  }

  @Test
  void aFallNeedsAWholeNonNegativeDistanceAndNothingElse() throws Exception {
    assertRejected("{\"type\":\"start_fall\",\"distanceFeet\":-10}", null);
    assertRejected("{\"type\":\"start_fall\"}", null);
    assertRejected("{\"type\":\"start_fall\",\"distanceFeet\":10,\"extra\":true}", null);
  }

  @Test
  void aHiddenHazardWithDetectionAndDamageLoads() throws Exception {
    try {
      loader.loadFolder(Path.of("src/test/resources/content-fixtures/step7-combat"), List.of());
    } catch (ContentInvalid error) {
      throw new AssertionError(error.findings().toString(), error);
    }
  }
}
