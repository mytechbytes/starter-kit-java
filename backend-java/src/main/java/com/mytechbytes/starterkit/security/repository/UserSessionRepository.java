package com.mytechbytes.starterkit.security.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.security.entity.UserSession;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface UserSessionRepository extends Repository<UserSession, UUID> {

    UserSession saveAndFlush(UserSession session);

    Optional<UserSession> findById(UUID id);

    @Query("SELECT s FROM UserSession s WHERE s.userId = :userId AND s.revokedAt IS NULL")
    List<UserSession> notEndedOf(@Param("userId") UUID userId);

    /** Those neither ended nor past their end, the most recently used first. */
    @Query("""
            SELECT s FROM UserSession s WHERE s.userId = :userId AND s.revokedAt IS NULL AND s.expiresAt > :now
            AND s.viewerId IS NULL ORDER BY s.lastActiveAt DESC, s.id""")
    List<UserSession> running(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM UserSession s WHERE s.userId = :userId")
    void removeAll(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM user_sessions WHERE expires_at < :before""")
    int removeExpired(@Param("before") Instant before);
}
