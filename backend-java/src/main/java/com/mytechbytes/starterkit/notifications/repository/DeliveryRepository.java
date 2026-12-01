package com.mytechbytes.starterkit.notifications.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.notifications.entity.Delivery;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface DeliveryRepository extends Repository<Delivery, UUID> {

    Delivery save(Delivery delivery);

    Optional<Delivery> findById(UUID id);

    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM notification_deliveries WHERE user_id = :userId")
    void removeOf(@Param("userId") UUID userId);

    /** The messages due, held until the transaction ends; those another worker holds are passed over. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM notification_deliveries
            WHERE status IN ('pending', 'sending') AND next_attempt_at <= :now
            ORDER BY next_attempt_at LIMIT :most FOR UPDATE SKIP LOCKED""")
    List<Delivery> due(@Param("now") Instant now, @Param("most") int most);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM notification_deliveries
            WHERE status IN ('sent', 'failed', 'skipped') AND created_at < :before""")
    int removeFinished(@Param("before") Instant before);

    /** The records after an id that hold something encrypted, a page at a time: id and value. */
    @Query(nativeQuery = true, value = """
            SELECT id, content_encrypted FROM notification_deliveries WHERE content_encrypted IS NOT NULL AND id > :after ORDER BY id LIMIT 500""")
    List<Object[]> contentsAfter(@Param("after") UUID after);

    /** Stores a value in place of the one read, if that is still there. */
    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE notification_deliveries SET content_encrypted = :next WHERE id = :id AND content_encrypted = :was""")
    void replaceContent(@Param("id") UUID id, @Param("was") byte[] was, @Param("next") byte[] next);
}
