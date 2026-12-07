package com.github.sbadolankaur.rpg.platform.account;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.identity.application.PasswordPolicy;
import com.github.sbadolankaur.rpg.identity.domain.AppUser;
import com.github.sbadolankaur.rpg.identity.persistence.AppUserRepository;
import com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountSettings {
  private final AppUserRepository users;
  private final PasswordEncoder passwords;
  private final JdbcClient jdbc;
  private final boolean jdbcSessions;

  public AccountSettings(
      AppUserRepository users,
      PasswordEncoder passwords,
      JdbcClient jdbc,
      @Value("${app.jdbc-sessions:true}") boolean jdbcSessions) {
    this.users = users;
    this.passwords = passwords;
    this.jdbc = jdbc;
    this.jdbcSessions = jdbcSessions;
  }

  @Transactional(readOnly = true)
  public AppUser account(UUID id) {
    return users.findById(id).orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  @Transactional(readOnly = true)
  public Optional<AppUserPrincipal> currentPrincipal(AppUserPrincipal current) {
    return users
        .findById(current.getId())
        .filter(
            user ->
                user.isActive() && user.getCredentialVersion() == current.getCredentialVersion())
        .map(
            user -> {
              var principal = new AppUserPrincipal(user);
              principal.eraseCredentials();
              return principal;
            });
  }

  public void recordSignIn(AppUserPrincipal principal) {
    jdbc.sql(
            """
        UPDATE app_user SET last_sign_in_at = ?
        WHERE id = ? AND active AND credential_version = ?
        """)
        .params(
            OffsetDateTime.now(ZoneOffset.UTC), principal.getId(), principal.getCredentialVersion())
        .update();
  }

  @Transactional
  public PasswordChange changePassword(
      AppUserPrincipal principal, String sessionId, String currentPassword, String newPassword) {
    AppUser user = lockCurrent(principal);
    if (currentPassword == null
        || currentPassword.isEmpty()
        || currentPassword.length() > PasswordPolicy.MAX_CHARACTERS * 2
        || currentPassword.codePointCount(0, currentPassword.length())
            > PasswordPolicy.MAX_CHARACTERS
        || !passwords.matches(currentPassword, user.getPasswordHash())) {
      throw new CampaignException(new FieldError("currentPassword", "INCORRECT"));
    }
    if (!PasswordPolicy.hasValidLength(newPassword)) {
      String code =
          newPassword == null
                  || newPassword.codePointCount(0, newPassword.length())
                      < PasswordPolicy.MIN_CHARACTERS
              ? "TOO_SHORT"
              : "TOO_LONG";
      throw new CampaignException(new FieldError("newPassword", code));
    }
    if (PasswordPolicy.isCommon(newPassword)) {
      throw new CampaignException(new FieldError("newPassword", "TOO_COMMON"));
    }
    if (currentPassword.equals(newPassword)) {
      throw new CampaignException(new FieldError("newPassword", "INCORRECT"));
    }
    user.changePassword(passwords.encode(newPassword), false);
    int ended =
        jdbcSessions
            ? jdbc.sql("DELETE FROM spring_session WHERE principal_name = ? AND session_id <> ?")
                .params(user.getUsername(), sessionId)
                .update()
            : 0;
    var updated = new AppUserPrincipal(user);
    updated.eraseCredentials();
    return new PasswordChange(updated, ended);
  }

  @Transactional
  public AppUser preferences(
      AppUserPrincipal principal, boolean shortcuts, String theme, Boolean effects) {
    if (!Set.of("system", "dark", "light").contains(theme)) {
      throw new CampaignException(new FieldError("theme", "UNKNOWN_VALUE"));
    }
    AppUser user = lockCurrent(principal);
    user.setPreferences(shortcuts, theme, effects);
    return user;
  }

  public List<SessionView> sessions(String username, String currentSession) {
    if (!jdbcSessions) {
      return List.of();
    }
    return jdbc.sql(
            """
        SELECT primary_id, creation_time, last_access_time, session_id = ? AS current,
               client_device
        FROM spring_session
        WHERE principal_name = ? AND expiry_time > ? AND creation_time > ?
        ORDER BY last_access_time DESC, primary_id
        """)
        .params(
            currentSession,
            username,
            System.currentTimeMillis(),
            Instant.now().minusSeconds(14 * 86400L).toEpochMilli())
        .query(
            (row, index) ->
                new SessionView(
                    UUID.fromString(row.getString("primary_id")),
                    Instant.ofEpochMilli(row.getLong("creation_time")),
                    Instant.ofEpochMilli(row.getLong("last_access_time")),
                    row.getBoolean("current"),
                    row.getString("client_device")))
        .list();
  }

  public boolean revokeSession(String username, UUID handle, String currentSession) {
    if (!jdbcSessions) {
      throw new CampaignException(Code.NOT_FOUND);
    }
    return jdbc.sql(
            """
        DELETE FROM spring_session
        WHERE primary_id = ? AND principal_name = ?
        RETURNING session_id = ? AS current
        """)
        .params(handle.toString(), username, currentSession)
        .query(Boolean.class)
        .optional()
        .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  public void recordDevice(String sessionId, String userAgent) {
    if (!jdbcSessions || userAgent == null || userAgent.isBlank()) {
      return;
    }
    String device = userAgent.replaceAll("[\\p{Cntrl}]", "").strip();
    if (device.length() > 250) {
      device = device.substring(0, 250);
    }
    jdbc.sql(
            """
        UPDATE spring_session SET client_device = ?
        WHERE session_id = ? AND client_device IS NULL
        """)
        .params(device, sessionId)
        .update();
  }

  private AppUser lockCurrent(AppUserPrincipal principal) {
    return users
        .lockById(principal.getId())
        .filter(
            user ->
                user.isActive() && user.getCredentialVersion() == principal.getCredentialVersion())
        .orElseThrow(() -> new CampaignException(Code.FORBIDDEN));
  }

  public record PasswordChange(AppUserPrincipal principal, int sessionsEnded) {}

  public record SessionView(
      UUID id, Instant createdAt, Instant lastActiveAt, boolean current, String device) {}
}
