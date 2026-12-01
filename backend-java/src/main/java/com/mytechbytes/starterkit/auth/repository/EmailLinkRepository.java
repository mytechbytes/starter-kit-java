package com.mytechbytes.starterkit.auth.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.EmailLink;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface EmailLinkRepository extends Repository<EmailLink, UUID> {

    EmailLink save(EmailLink link);

    @Query("SELECT l FROM EmailLink l WHERE l.tokenHash = :hash AND l.usedAt IS NULL AND l.expiresAt > :now")
    Optional<EmailLink> findWorking(@Param("hash") byte[] hash, @Param("now") Instant now);

    /** The links of a purpose still waiting to be followed, the newest first. */
    @Query("""
            SELECT l FROM EmailLink l WHERE l.userId = :userId AND l.purpose = :purpose AND l.usedAt IS NULL
            AND l.expiresAt > :now ORDER BY l.createdAt DESC""")
    List<EmailLink> waiting(@Param("userId") UUID userId, @Param("purpose") String purpose,
            @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM EmailLink l WHERE l.userId = :userId")
    void removeAll(@Param("userId") UUID userId);

    /** Spends a link, once: the number of rows changed is 0 for one spent or out of date. */
    @Modifying(flushAutomatically = true)
    @Query("UPDATE EmailLink l SET l.usedAt = :now WHERE l.id = :id AND l.usedAt IS NULL AND l.expiresAt > :now")
    int use(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE EmailLink l SET l.usedAt = :now WHERE l.userId = :userId AND l.purpose = :purpose AND l.usedAt IS NULL")
    int end(@Param("userId") UUID userId, @Param("purpose") String purpose, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM email_verifications WHERE expires_at < :before""")
    int removeExpired(@Param("before") Instant before);
}
