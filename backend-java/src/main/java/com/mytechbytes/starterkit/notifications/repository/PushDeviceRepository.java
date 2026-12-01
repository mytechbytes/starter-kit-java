package com.mytechbytes.starterkit.notifications.repository;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.notifications.entity.PushDevice;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface PushDeviceRepository extends Repository<PushDevice, UUID> {

    /** Makes changes to one person's browsers wait for each other until the transaction ends. */
    @Query(nativeQuery = true, value = """
            SELECT CAST(pg_advisory_xact_lock(hashtext('push_subscriptions:' || :userId)) AS text)""")
    String lock(@Param("userId") String userId);

    /** Adds a browser, or moves the one with this address to this person and sign-in. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO push_subscriptions (id, user_id, session_id, endpoint_hash, subscription, device)
            VALUES (:id, :userId, :sessionId, :hash, :subscription, :device)
            ON CONFLICT (endpoint_hash) DO UPDATE SET user_id = EXCLUDED.user_id, session_id = EXCLUDED.session_id,
                subscription = EXCLUDED.subscription, device = EXCLUDED.device""")
    void save(@Param("id") UUID id, @Param("userId") UUID userId, @Param("sessionId") UUID sessionId,
            @Param("hash") byte[] hash, @Param("subscription") byte[] subscription, @Param("device") String device);

    /** A person's browsers, the newest first. */
    @Query("SELECT d FROM PushDevice d WHERE d.userId = :userId ORDER BY d.createdAt DESC, d.id DESC")
    List<PushDevice> of(@Param("userId") UUID userId);

    /** Those whose sign-in still stands: nothing goes to a browser whose sign-in has ended, run out or is gone. */
    @Query(nativeQuery = true, value = """
            SELECT d.* FROM push_subscriptions d JOIN user_sessions s ON s.id = d.session_id
            WHERE d.user_id = :userId AND s.revoked_at IS NULL AND s.expires_at > now()
            ORDER BY d.created_at DESC, d.id DESC""")
    List<PushDevice> live(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM PushDevice d WHERE d.userId = :userId AND d.id = :id")
    int remove(@Param("userId") UUID userId, @Param("id") UUID id);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PushDevice d WHERE d.endpointHash = :hash")
    void forget(@Param("hash") byte[] hash);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PushDevice d WHERE d.userId = :userId")
    void removeAll(@Param("userId") UUID userId);

    /** The records after an id that hold something encrypted, a page at a time: id and value. */
    @Query(nativeQuery = true, value = """
            SELECT id, subscription, endpoint_hash FROM push_subscriptions WHERE subscription IS NOT NULL AND id > :after ORDER BY id LIMIT 500""")
    List<Object[]> subscriptionsAfter(@Param("after") UUID after);

    /** Stores a value in place of the one read, if that is still there. */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE push_subscriptions SET subscription = :next WHERE id = :id AND subscription = :was""")
    void replaceSubscription(@Param("id") UUID id, @Param("was") byte[] was, @Param("next") byte[] next);
}
