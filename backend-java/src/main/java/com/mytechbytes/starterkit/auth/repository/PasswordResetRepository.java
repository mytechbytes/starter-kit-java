package com.mytechbytes.starterkit.auth.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.PasswordReset;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface PasswordResetRepository extends Repository<PasswordReset, UUID> {

    PasswordReset save(PasswordReset reset);

    @Query("SELECT r FROM PasswordReset r WHERE r.tokenHash = :hash AND r.usedAt IS NULL AND r.expiresAt > :now")
    Optional<PasswordReset> findWorking(@Param("hash") byte[] hash, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE PasswordReset r SET r.usedAt = :now WHERE r.id = :id AND r.usedAt IS NULL AND r.expiresAt > :now")
    int use(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE PasswordReset r SET r.usedAt = :now WHERE r.userId = :userId AND r.usedAt IS NULL")
    int endAll(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PasswordReset r WHERE r.userId = :userId")
    void removeAll(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM password_resets WHERE expires_at < :before""")
    int removeExpired(@Param("before") Instant before);
}
