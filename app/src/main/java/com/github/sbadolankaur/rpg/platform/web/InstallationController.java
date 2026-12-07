package com.github.sbadolankaur.rpg.platform.web;

import com.github.sbadolankaur.rpg.encounter.application.PathfinderHealth;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class InstallationController {
  private final JdbcClient jdbc;
  private final PathfinderHealth pathfinder;
  private final Path assets;
  private final String version;

  InstallationController(
      JdbcClient jdbc,
      PathfinderHealth pathfinder,
      @Value("${app.asset-dir:/data/assets}") Path assets,
      @Value("${RPG_VERSION:Development}") String version) {
    this.jdbc = jdbc;
    this.pathfinder = pathfinder;
    this.assets = assets;
    this.version = version;
  }

  @GetMapping("/admin/status")
  String status(@RequestParam(defaultValue = "false") boolean details, Model model) {
    model.addAttribute("details", details);
    model.addAttribute("appVersion", version);
    model.addAttribute("pathfinder", pathfinder.status());
    try {
      model.addAttribute(
          "databaseBytes",
          jdbc.sql("SELECT pg_database_size(current_database())").query(Long.class).single());
      model.addAttribute("database", "Available");
    } catch (DataAccessException unavailable) {
      model.addAttribute("database", "Unavailable");
    }
    try (var files = Files.walk(assets)) {
      model.addAttribute(
          "assetBytes",
          files
              .filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
              .mapToLong(InstallationController::size)
              .sum());
      model.addAttribute("volumeFreeBytes", Files.getFileStore(assets).getUsableSpace());
    } catch (IOException | UncheckedIOException unavailable) {
      model.addAttribute("assetBytes", null);
      model.addAttribute("volumeFreeBytes", null);
    }
    if (details) {
      model.addAttribute("javaVersion", Runtime.version().toString());
      model.addAttribute(
          "platform", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
    }
    return "admin-status";
  }

  private static long size(Path file) {
    try {
      return Files.size(file);
    } catch (IOException unavailable) {
      throw new UncheckedIOException(unavailable);
    }
  }
}
