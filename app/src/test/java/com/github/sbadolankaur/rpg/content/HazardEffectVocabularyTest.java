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
  private static final String MONSTER = "monsters/ankheg.json";
  private static final String DAMAGE_EFFECT =
      "\\{\\s*\"type\": \"damage\",\\s*\"roll\": \"([^\"]+)\",\\s*\"damageType\": \"([a-z]+)\"\\s*\\}";
  private final PackLoader loader = new PackLoader();

  /** The bundled pack with the first damage effect of the ankheg replaced by the given JSON. */
  private static Map<String, byte[]> withEffect(String replacement) throws Exception {
    var files = new HashMap<>(PackInput.readFolder(Path.of("src/main/resources/content/srd-5.1")));
    var json = new String(files.get(MONSTER), StandardCharsets.UTF_8);
    var changed = json.replaceFirst(DAMAGE_EFFECT, replacement);
    assertThat(changed).isNotEqualTo(json);
    files.put(MONSTER, changed.getBytes(StandardCharsets.UTF_8));
    return files;
  }

  private void assertRejected(String replacement, String rule) throws Exception {
    var files = withEffect(replacement);
    assertThatThrownBy(() -> loader.load(files, true, List.of()))
        .isInstanceOfSatisfying(
            ContentInvalid.class,
            error -> {
              assertThat(error.findings()).extracting(ContentFinding::file).contains(MONSTER);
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
                + "\"effects\":[{\"type\":\"damage\",\"roll\":\"$1\",\"damageType\":\"$2\"},"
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
}
