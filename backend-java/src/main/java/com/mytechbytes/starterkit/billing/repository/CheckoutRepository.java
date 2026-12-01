package com.mytechbytes.starterkit.billing.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Checkout;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CheckoutRepository extends JpaRepository<Checkout, UUID> {

    /** The one waiting for an invoice's money, if any: there is one at most. */
    @Query("SELECT c FROM Checkout c WHERE c.invoiceId = :invoiceId AND c.status IN ('creating', 'open')")
    Optional<Checkout> open(@Param("invoiceId") UUID invoiceId);

    Optional<Checkout> findByProviderAndLinkId(String provider, String linkId);

    Optional<Checkout> findByProviderAndProviderPaymentId(String provider, String providerPaymentId);

    @Query("SELECT c.invoiceId FROM Checkout c WHERE c.id = :id")
    Optional<UUID> invoiceOf(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Checkout c WHERE c.id = :id")
    Optional<Checkout> locked(@Param("id") UUID id);

    @Query(nativeQuery = true, value = """
            SELECT id FROM checkouts
            WHERE (status IN ('creating', 'open', 'returning') OR cancel_wanted) AND check_at <= :now
            ORDER BY check_at, id LIMIT :most""")
    List<UUID> due(@Param("now") Instant now, @Param("most") int most);

    /** Open pages whose invoice can no longer take what they ask for: paid otherwise, cancelled, or partly paid. */
    @Query(nativeQuery = true, value = """
            SELECT c.id FROM checkouts c
            JOIN invoices i ON i.id = c.invoice_id
            WHERE c.status = 'open' AND c.kind = 'link' AND (i.status NOT IN ('pending', 'partially_paid')
                OR i.total_minor - i.paid_minor - i.credited_minor - (
                    SELECT COALESCE(sum(p.amount_minor), 0) FROM payments p
                    WHERE p.invoice_id = i.id AND p.kind = 'payment' AND p.status = 'pending') < c.amount_minor)
            ORDER BY c.id LIMIT :most""")
    List<UUID> unpayable(@Param("most") int most);

    /** Money received that fits no invoice, with the invoice's number and the team's name. */
    @Query(nativeQuery = true, value = """
            SELECT c.id, i.number, t.name FROM checkouts c
            JOIN invoices i ON i.id = c.invoice_id
            JOIN teams t ON t.id = c.team_id
            WHERE c.status IN ('unapplied', 'returning')
            ORDER BY c.received_at, c.id LIMIT 200""")
    List<Object[]> unapplied();

    /** Charges not yet asked for are given up, as when a team's card goes. */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE checkouts SET status = 'cancelled', note = 'no longer to be charged'
            WHERE team_id = :teamId AND kind = 'charge' AND status IN ('creating', 'open') AND asked_payment_id = ''""")
    void withdrawCharges(@Param("teamId") UUID teamId);
}
