package com.github.sbadolankaur.rpg.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoundedZipTest {
  @Test
  void validatesPackRatioFromAnOnDiskArchive(@TempDir Path folder) throws Exception {
    byte[] expanded = new byte[32 * 1024];
    var compressed = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(compressed)) {
      zip.putNextEntry(new ZipEntry("definition.json"));
      zip.write(expanded);
      zip.closeEntry();
    }
    Path path = Files.write(folder.resolve("pack.zip"), compressed.toByteArray());
    var limits = new BoundedZip.Limits(100_000, 100_000, 1, 200, 100);
    assertThatThrownBy(() -> BoundedZip.read(path, limits, name -> 65_536))
        .isInstanceOf(BoundedZip.Invalid.class)
        .hasMessage("compression-ratio");
    assertThat(BoundedZip.read(path, 100_000, 1, 200, name -> 65_536).get("definition.json"))
        .containsExactly(expanded);
  }
}
