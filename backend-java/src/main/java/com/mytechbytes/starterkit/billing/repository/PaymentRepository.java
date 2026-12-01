package com.mytechbytes.starterkit.billing.repository;

import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByIdempotencyKey(UUID key);

    /** The invoice a payment is against, without taking the payment up: the invoice is locked first. */
    @Query("SELECT p.invoiceId FROM Payment p WHERE p.id = :id")
    Optional<UUID> invoiceOf(@Param("id") UUID id);

    /** Promised against an invoice and not yet received. */
    @Query("""
            SELECT coalesce(sum(p.amountMinor), 0) FROM Payment p
            WHERE p.invoiceId = :invoiceId AND p.kind = 'payment' AND p.status = 'pending'""")
    long awaited(@Param("invoiceId") UUID invoiceId);

    /** Given back from a payment, or being given back. */
    @Query("""
            SELECT coalesce(sum(p.amountMinor), 0) FROM Payment p
            WHERE p.refundsPaymentId = :paymentId AND p.status IN ('pending', 'paid')""")
    long reserved(@Param("paymentId") UUID paymentId);

    /** Being given back from an invoice's money, and not yet gone. */
    @Query("""
            SELECT coalesce(sum(p.amountMinor), 0) FROM Payment p
            WHERE p.invoiceId = :invoiceId AND p.kind = 'refund' AND p.status = 'pending'""")
    long returning(@Param("invoiceId") UUID invoiceId);

    /** Given back from a payment, and gone. */
    @Query("SELECT coalesce(sum(p.amountMinor), 0) FROM Payment p WHERE p.refundsPaymentId = :paymentId AND p.status = 'paid'")
    long given(@Param("paymentId") UUID paymentId);

    /** Records a provider knows by a name of its own. */
    @Query("""
            SELECT p FROM Payment p WHERE p.provider = :provider AND p.reference = :reference AND p.kind = :kind
            ORDER BY p.createdAt""")
    java.util.List<Payment> fromProvider(@Param("provider") String provider, @Param("reference") String reference,
            @Param("kind") String kind);

    /** Refunds awaited from a provider that are to be asked about. */
    @Query(nativeQuery = true, value = """
            SELECT id FROM payments WHERE status = 'pending' AND check_at <= :now ORDER BY check_at, id LIMIT :most""")
    java.util.List<UUID> dueRefunds(@Param("now") java.time.Instant now, @Param("most") int most);

    @Query("""
            SELECT count(p) > 0 FROM Payment p
            WHERE p.refundsPaymentId = :paymentId AND p.status IN ('pending', 'paid')""")
    boolean hasRefunds(@Param("paymentId") UUID paymentId);
}
