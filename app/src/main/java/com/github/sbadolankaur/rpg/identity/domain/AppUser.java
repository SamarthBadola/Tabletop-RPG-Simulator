package com.github.sbadolankaur.rpg.identity.domain;

import com.github.sbadolankaur.rpg.platform.ServerIds;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "app_user")
public class AppUser {
  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "username", nullable = false, unique = true, length = 50)
  private String username;

  @Column(name = "password_hash", nullable = false, columnDefinition = "text")
  private String passwordHash;

  @Column(name = "display_name", nullable = false, length = 80)
  private String displayName;

  @Column(name = "instance_admin", nullable = false)
  private boolean instanceAdmin;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private boolean active = true;

  @Column(name = "must_change_password", nullable = false)
  private boolean mustChangePassword;

  @Column(name = "credential_version", nullable = false)
  private long credentialVersion;

  @Column(name = "last_sign_in_at")
  private Instant lastSignInAt;

  @Column(nullable = false)
  private boolean shortcuts;

  @Column(nullable = false)
  private boolean effects = true;

  @Column(nullable = false)
  private String theme = "system";

  protected AppUser() {}

  public AppUser(
      String username,
      String passwordHash,
      String displayName,
      boolean instanceAdmin,
      Instant createdAt) {
    this.id = ServerIds.at(createdAt);
    this.username = username;
    this.passwordHash = passwordHash;
    this.displayName = displayName;
    this.instanceAdmin = instanceAdmin;
    this.createdAt = createdAt;
  }

  public UUID getId() {
    return id;
  }

  public String getUsername() {
    return username;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public String getDisplayName() {
    return displayName;
  }

  public boolean isInstanceAdmin() {
    return instanceAdmin;
  }

  public boolean isActive() {
    return active;
  }

  public boolean mustChangePassword() {
    return mustChangePassword;
  }

  public long getCredentialVersion() {
    return credentialVersion;
  }

  public Instant getLastSignInAt() {
    return lastSignInAt;
  }

  public boolean isShortcuts() {
    return shortcuts;
  }

  public boolean isEffects() {
    return effects;
  }

  public String getTheme() {
    return theme;
  }

  public void deactivate() {
    active = false;
    credentialVersion++;
  }

  public void changePassword(String hash, boolean temporary) {
    passwordHash = hash;
    mustChangePassword = temporary;
    credentialVersion++;
  }

  public void setPreferences(boolean shortcuts, String theme, Boolean effects) {
    this.shortcuts = shortcuts;
    if (effects != null) this.effects = effects;
    this.theme = theme;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
