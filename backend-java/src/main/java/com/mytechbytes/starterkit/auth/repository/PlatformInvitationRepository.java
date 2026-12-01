package com.mytechbytes.starterkit.auth.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.PlatformInvitation;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface PlatformInvitationRepository extends Repository<PlatformInvitation, UUID> {

    PlatformInvitation save(PlatformInvitation invitation);

    @Query("""
            SELECT i FROM PlatformInvitation i WHERE i.tokenHash = :hash AND i.acceptedAt IS NULL
            AND i.revokedAt IS NULL AND i.expiresAt > :now""")
    Optional<PlatformInvitation> findOpen(@Param("hash") byte[] hash, @Param("now") Instant now);

    /** Takes up an invitation, once: the number of rows changed is 0 for one that no longer works. */
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE PlatformInvitation i SET i.acceptedAt = :now WHERE i.id = :id AND i.acceptedAt IS NULL
            AND i.revokedAt IS NULL AND i.expiresAt > :now""")
    int accept(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE PlatformInvitation i SET i.revokedAt = :now WHERE i.userId = :userId AND i.acceptedAt IS NULL
            AND i.revokedAt IS NULL""")
    int end(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PlatformInvitation i WHERE i.userId = :userId")
    void removeAll(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM user_invitations WHERE expires_at < :before""")
    int removeExpired(@Param("before") Instant before);
}
