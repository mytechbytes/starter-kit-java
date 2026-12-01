package com.mytechbytes.starterkit.security.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.security.entity.SecuritySettings;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface SecuritySettingsRepository extends Repository<SecuritySettings, UUID> {

    Optional<SecuritySettings> findById(UUID userId);

    SecuritySettings saveAndFlush(SecuritySettings settings);

    /** 0 if this time step, or a later one, has been used. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE SecuritySettings s SET s.lastStep = :step WHERE s.userId = :userId AND s.lastStep < :step")
    int claimStep(@Param("userId") UUID userId, @Param("step") long step);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM SecuritySettings s WHERE s.userId = :userId")
    int remove(@Param("userId") UUID userId);

    /** The records after an id that hold something encrypted, a page at a time: id and value. */
    @Query(nativeQuery = true, value = """
            SELECT user_id, totp_secret_encrypted FROM user_security_settings WHERE totp_secret_encrypted IS NOT NULL AND user_id > :after ORDER BY user_id LIMIT 500""")
    List<Object[]> secretsAfter(@Param("after") UUID after);

    /** Stores a value in place of the one read, if that is still there. */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE user_security_settings SET totp_secret_encrypted = :next WHERE user_id = :id AND totp_secret_encrypted = :was""")
    void replaceSecret(@Param("id") UUID id, @Param("was") byte[] was, @Param("next") byte[] next);
}
