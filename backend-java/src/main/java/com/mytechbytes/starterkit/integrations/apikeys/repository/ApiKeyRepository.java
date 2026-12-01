package com.mytechbytes.starterkit.integrations.apikeys.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.integrations.apikeys.entity.ApiKey;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface ApiKeyRepository extends Repository<ApiKey, UUID> {

    ApiKey saveAndFlush(ApiKey key);

    Optional<ApiKey> findById(UUID id);

    /** The key of a hash, unless its team is deleted. */
    @Query(nativeQuery = true, value = """
            SELECT k.* FROM api_keys k JOIN teams t ON t.id = k.team_id AND t.deleted_at IS NULL
            WHERE k.secret_hash = :hash""")
    Optional<ApiKey> byHash(@Param("hash") byte[] hash);

    /** Those neither revoked nor expired. */
    @Query("SELECT count(k) FROM ApiKey k WHERE k.teamId = :teamId AND k.revokedAt IS NULL AND k.expiresAt > :now")
    long live(@Param("teamId") UUID teamId, @Param("now") Instant now);

    /**
     * A team's keys, the newest first. Each row: id, name, prefix, permissions separated by commas, rate, maker, maker's
     * name, made, expires, last used, revoked.
     */
    @Query(nativeQuery = true, value = """
            SELECT k.id, k.name, k.prefix, array_to_string(k.permissions, ','), k.rate_per_minute, k.created_by,
                   COALESCE(p.display_name, ''), k.created_at, k.expires_at, k.last_used_at, k.revoked_at
            FROM api_keys k LEFT JOIN user_profiles p ON p.user_id = k.created_by
            WHERE k.team_id = :teamId ORDER BY k.created_at DESC, k.id DESC LIMIT 100""")
    List<Object[]> of(@Param("teamId") UUID teamId);
}
