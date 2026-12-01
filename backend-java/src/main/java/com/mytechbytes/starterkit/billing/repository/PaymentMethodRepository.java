package com.mytechbytes.starterkit.billing.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.PaymentMethod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentMethodRepository extends JpaRepository<PaymentMethod, UUID> {

    /** A team's cards, newest first. */
    @Query("SELECT m FROM PaymentMethod m WHERE m.teamId = :teamId ORDER BY m.createdAt DESC, m.id DESC")
    List<PaymentMethod> of(@Param("teamId") UUID teamId);

    @Query("SELECT m.teamId FROM PaymentMethod m WHERE m.id = :id")
    java.util.Optional<UUID> teamOf(@Param("id") UUID id);

    /** The card the provider's news speaks of, by the page it was saved on or its own name. */
    @Query(nativeQuery = true, value = """
            SELECT id FROM payment_methods
            WHERE provider = :provider AND ((:link <> '' AND link_id = :link) OR (:card <> '' AND token_id = :card))
            ORDER BY created_at DESC LIMIT 1""")
    List<UUID> named(@Param("provider") String provider, @Param("link") String link, @Param("card") String card);

    @Query(nativeQuery = true, value = """
            SELECT id FROM payment_methods WHERE check_at <= :now ORDER BY check_at, id LIMIT :most""")
    List<UUID> due(@Param("now") Instant now, @Param("most") int most);
}
