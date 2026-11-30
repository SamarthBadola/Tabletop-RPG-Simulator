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
