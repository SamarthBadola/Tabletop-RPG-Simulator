package com.github.sbadolankaur.rpg.campaign.web;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.web.multipart.MultipartFile;

record ArchiveUpload(Path path, boolean temporary) implements AutoCloseable {
  static ArchiveUpload open(HttpServletRequest request, MultipartFile file) throws IOException {
    if (request.getAttribute(ArchiveMultipartFilter.ARCHIVE_PATH) instanceof Path path)
      return new ArchiveUpload(path, false);
    Path path = Files.createTempFile("rpg-archive-", ".zip");
    try {
      file.transferTo(path);
      return new ArchiveUpload(path, true);
    } catch (IOException | RuntimeException failure) {
      Files.deleteIfExists(path);
      throw failure;
    }
  }

  String digest() throws IOException {
    try (var input = new DigestInputStream(Files.newInputStream(path), sha256())) {
      input.transferTo(OutputStream.nullOutputStream());
      return HexFormat.of().formatHex(input.getMessageDigest().digest());
    }
  }

  @Override
  public void close() throws IOException {
    if (temporary) Files.deleteIfExists(path);
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
