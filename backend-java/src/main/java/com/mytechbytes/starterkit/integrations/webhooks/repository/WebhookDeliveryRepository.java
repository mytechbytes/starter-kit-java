package com.mytechbytes.starterkit.integrations.webhooks.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.integrations.webhooks.entity.WebhookDelivery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface WebhookDeliveryRepository extends Repository<WebhookDelivery, UUID> {

    WebhookDelivery save(WebhookDelivery delivery);

    Optional<WebhookDelivery> findById(UUID id);

    @Query("SELECT d FROM WebhookDelivery d WHERE d.webhookId = :webhookId ORDER BY d.createdAt DESC, d.id DESC")
    Page<WebhookDelivery> of(@Param("webhookId") UUID webhookId, Pageable page);

    /** Those due, held until the transaction ends; those another worker holds are passed over. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM webhook_deliveries
            WHERE status IN ('pending', 'sending') AND next_attempt_at <= :now
            ORDER BY next_attempt_at LIMIT :most FOR UPDATE SKIP LOCKED""")
    List<WebhookDelivery> due(@Param("now") Instant now, @Param("most") int most);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM webhook_deliveries
            WHERE created_at < :before AND status IN ('sent', 'failed', 'skipped')""")
    int removeFinished(@Param("before") Instant before);
}
