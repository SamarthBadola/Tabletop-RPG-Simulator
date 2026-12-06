package com.github.sbadolankaur.rpg.identity.persistence;

import com.github.sbadolankaur.rpg.identity.domain.AppUser;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {
  Optional<AppUser> findByUsername(String username);

  boolean existsByUsername(String username);

  Page<AppUser> findByUsernameStartingWith(String prefix, Pageable pageable);

  long countByInstanceAdminTrueAndActiveTrue();

  Optional<AppUser> findByInstanceAdminTrue();

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select account from AppUser account where account.id = :id")
  Optional<AppUser> lockById(UUID id);
}
