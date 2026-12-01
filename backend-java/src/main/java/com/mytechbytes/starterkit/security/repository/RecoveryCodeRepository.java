package com.mytechbytes.starterkit.security.repository;

import java.time.Instant;
import java.util.UUID;

import com.mytechbytes.starterkit.security.entity.RecoveryCode;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RecoveryCodeRepository extends Repository<RecoveryCode, UUID> {

    RecoveryCode save(RecoveryCode code);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM RecoveryCode c WHERE c.userId = :userId")
    void removeAll(@Param("userId") UUID userId);

    /** Spends a code, once. */
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE RecoveryCode c SET c.usedAt = :now
            WHERE c.userId = :userId AND c.codeHash = :hash AND c.usedAt IS NULL""")
    int use(@Param("userId") UUID userId, @Param("hash") byte[] hash, @Param("now") Instant now);

    @Query("SELECT count(c) FROM RecoveryCode c WHERE c.userId = :userId AND c.usedAt IS NULL")
    long left(@Param("userId") UUID userId);
}
