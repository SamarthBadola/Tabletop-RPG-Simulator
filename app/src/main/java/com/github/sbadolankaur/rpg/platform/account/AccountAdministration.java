package com.github.sbadolankaur.rpg.platform.account;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.FormTokens;
import com.github.sbadolankaur.rpg.identity.domain.AppUser;
import com.github.sbadolankaur.rpg.identity.persistence.AppUserRepository;
import com.github.sbadolankaur.rpg.identity.persistence.InstanceStateRepository;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountAdministration {
  private static final Logger LOG = LoggerFactory.getLogger(AccountAdministration.class);
  private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
  private static final String RESET = "admin-password-reset";

  private final AppUserRepository users;
  private final InstanceStateRepository instance;
  private final FormTokens formTokens;
  private final JdbcClient jdbc;
  private final PasswordEncoder passwords;
  private final boolean jdbcSessions;
  private final SecureRandom random = new SecureRandom();

  public AccountAdministration(
      AppUserRepository users,
      InstanceStateRepository instance,
      FormTokens formTokens,
      JdbcClient jdbc,
      PasswordEncoder passwords,
      @Value("${app.jdbc-sessions:true}") boolean jdbcSessions) {
    this.users = users;
    this.instance = instance;
    this.formTokens = formTokens;
    this.jdbc = jdbc;
    this.passwords = passwords;
    this.jdbcSessions = jdbcSessions;
  }

  @Transactional(readOnly = true)
  public Page<AppUser> list(String prefix, int page, int size) {
    return users.findByUsernameStartingWith(
        prefix.toLowerCase(Locale.ROOT), PageRequest.of(page - 1, size, Sort.by("username")));
  }

  public UUID issueResetToken(String sessionId) {
    return formTokens.issue(sessionId, RESET);
  }

  @Transactional
  public AppUser deactivate(UUID actorId, UUID targetId) {
    lockAdministration();
    requireAdmin(actorId);
    AppUser target = lockUser(targetId);
    if (!target.isActive()) {
      return target;
    }
    if (target.isInstanceAdmin() && users.countByInstanceAdminTrueAndActiveTrue() == 1) {
      throw new CampaignException(Code.LAST_ADMINISTRATOR);
    }
    target.deactivate();
    endSessions(target.getUsername());
    audit(actorId, targetId, "account.deactivated");
    return target;
  }

  @Transactional
  public ResetResult reset(UUID actorId, UUID targetId, String sessionId, UUID formToken) {
    var result =
        formTokens.execute(
            sessionId,
            RESET,
            formToken,
            targetId.toString(),
            () -> {
              lockAdministration();
              requireAdmin(actorId);
              AppUser target = lockUser(targetId);
              if (!target.isActive()) {
                throw new CampaignException(Code.FORBIDDEN);
              }
              String password =
                  random
                      .ints(16, 0, ALPHABET.length())
                      .collect(
                          StringBuilder::new,
                          (text, index) -> text.append(ALPHABET.charAt(index)),
                          StringBuilder::append)
                      .toString();
              target.changePassword(passwords.encode(password), true);
              endSessions(target.getUsername());
              audit(actorId, targetId, "account.password_reset");
              return new FormTokens.Created<>("/admin/users", password);
            });
    return new ResetResult(lockUser(targetId), result.firstResponseValue(), result.replay());
  }

  /** Runs only from the local recovery command after operator authentication to the host. */
  @Transactional
  public void recoverAdministrator(String password) {
    lockAdministration();
    AppUser user =
        users
            .findByInstanceAdminTrue()
            .filter(AppUser::isActive)
            .orElseThrow(
                () -> new IllegalStateException("The installation has no active administrator."));
    AppUser admin = lockUser(user.getId());
    admin.changePassword(passwords.encode(password), false);
    endSessions(admin.getUsername());
    audit(admin.getId(), admin.getId(), "account.password_reset");
  }

  private void lockAdministration() {
    instance.lockById((short) 1).orElseThrow();
  }

  private void requireAdmin(UUID actorId) {
    AppUser actor = lockUser(actorId);
    if (!actor.isActive() || !actor.isInstanceAdmin() || actor.mustChangePassword()) {
      throw new CampaignException(Code.FORBIDDEN);
    }
  }

  private AppUser lockUser(UUID id) {
    return users.lockById(id).orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
  }

  private void endSessions(String username) {
    if (jdbcSessions) {
      jdbc.sql("DELETE FROM spring_session WHERE principal_name = ?").param(username).update();
    }
  }

  private void audit(UUID actorId, UUID targetId, String event) {
    OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
    jdbc.sql(
            """
        INSERT INTO account_admin_event (id, actor_id, target_id, event, occurred_at)
        VALUES (?, ?, ?, ?, ?)
        """)
        .params(ServerIds.at(now.toInstant()), actorId, targetId, event, now)
        .update();
    LOG.atInfo()
        .addKeyValue("event", event)
        .addKeyValue("principal_id", actorId)
        .addKeyValue("target_id", targetId)
        .log("Account administration");
  }

  public record ResetResult(AppUser user, String temporaryPassword, boolean replay) {}
}
