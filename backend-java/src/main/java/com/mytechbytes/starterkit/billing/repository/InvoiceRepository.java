package com.mytechbytes.starterkit.billing.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Invoice;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    /** The team an invoice is of, without taking the invoice up: its team is locked first. */
    @Query("SELECT i.teamId FROM Invoice i WHERE i.id = :id")
    Optional<UUID> teamOf(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM Invoice i WHERE i.id = :id")
    Optional<Invoice> locked(@Param("id") UUID id);

    boolean existsBySubscriptionIdAndPeriodStart(UUID subscriptionId, LocalDate periodStart);

    /** The issued invoice that still stands for a subscription's period. */
    @Query("""
            SELECT i.id FROM Invoice i WHERE i.subscriptionId = :subscriptionId AND i.periodStart = :start
            AND i.number IS NOT NULL AND i.status <> 'cancelled'""")
    Optional<UUID> ofPeriod(@Param("subscriptionId") UUID subscriptionId, @Param("start") LocalDate start);

    /** The year's next number. The row is held until the change ends, so numbers are given in order, without gaps. */
    @Query(nativeQuery = true, value = """
            INSERT INTO invoice_sequences (year, last_number) VALUES (:year, 1)
            ON CONFLICT (year) DO UPDATE SET last_number = invoice_sequences.last_number + 1
            RETURNING last_number""")
    int nextNumber(@Param("year") int year);

    /** Unpaid invoices past their day that nobody has been told of: id and team. */
    @Query(nativeQuery = true, value = """
            SELECT i.id, i.team_id FROM invoices i
            JOIN teams t ON t.id = i.team_id AND t.deleted_at IS NULL
            WHERE i.status IN ('pending', 'partially_paid') AND i.due_on < :today AND i.overdue_told_at IS NULL
            ORDER BY i.due_on, i.id
            LIMIT :most""")
    List<Object[]> overdueUntold(@Param("today") LocalDate today, @Param("most") int most);
}
