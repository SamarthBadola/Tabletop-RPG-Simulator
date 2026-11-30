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

/** The `condition` effect type that a poison uses to apply the poisoned condition. */
class ConditionEffectVocabularyTest {
  private static final String POISON = "poisons/poison.json";
  private final PackLoader loader = new PackLoader();

  private static Map<String, byte[]> withEffect(String replacement) throws Exception {
    var files =
        new HashMap<>(
            PackInput.readFolder(Path.of("src/test/resources/content-fixtures/sample-v1")));
    var poison =
        (tools.jackson.databind.node.ObjectNode)
            PackJson.parse(new String(files.get(POISON), StandardCharsets.UTF_8));
    poison.set("effects", PackJson.parse("[" + replacement + "]"));
    files.put(POISON, poison.toString().getBytes(StandardCharsets.UTF_8));
    return files;
  }

  private void assertRejected(String replacement) throws Exception {
    var files = withEffect(replacement);
    assertThatThrownBy(() -> loader.load(files, true, List.of()))
        .isInstanceOfSatisfying(
            ContentInvalid.class,
            error ->
                assertThat(error.findings()).extracting(ContentFinding::file).contains(POISON));
  }

  @Test
  void theRegistryExportsTheConditionEffectWithItsParameters() {
    var export = ContentVocabulary.export();
    assertThat(export).contains("\"effect-condition\"");
    assertThat(export).contains("\"required\" : [ \"type\", \"condition\" ]");
  }

  @Test
  void aConditionEffectNamingAConditionPassesTheRegistry() throws Exception {
    var files = withEffect("{\"type\":\"condition\",\"condition\":\"srd-5.1:poisoned\"}");
    assertThatCode(() -> loader.load(files, true, List.of())).doesNotThrowAnyException();
  }

  @Test
  void aConditionEffectNeedsANonEmptyConditionAndNothingElse() throws Exception {
    assertRejected("{\"type\":\"condition\"}");
    assertRejected("{\"type\":\"condition\",\"condition\":\"\"}");
    assertRejected("{\"type\":\"condition\",\"condition\":\"srd-5.1:poisoned\",\"extra\":1}");
  }
}
