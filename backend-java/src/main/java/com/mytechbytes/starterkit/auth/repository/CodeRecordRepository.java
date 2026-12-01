package com.mytechbytes.starterkit.auth.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.entity.CodeRecord;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface CodeRecordRepository extends Repository<CodeRecord, UUID> {

    CodeRecord save(CodeRecord record);

    /** Removes what was recorded of codes for an account or its number. */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true,
            value = "DELETE FROM otp_verifications WHERE user_id = :userId OR phone = :phone")
    void removeAll(@Param("userId") UUID userId, @Param("phone") String phone);

    @Query("""
            SELECT c FROM CodeRecord c WHERE c.phone = :phone AND c.purpose = :purpose AND c.status = 'sent'
            ORDER BY c.createdAt DESC""")
    Optional<CodeRecord> latestWaiting(@Param("phone") String phone, @Param("purpose") String purpose, Limit limit);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM otp_verifications WHERE created_at < :before""")
    int removeOlder(@Param("before") Instant before);
}
