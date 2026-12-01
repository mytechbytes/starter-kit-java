package com.mytechbytes.starterkit.billing.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.CreditApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CreditApplicationRepository extends JpaRepository<CreditApplication, UUID> {

    @Query("""
            SELECT coalesce(sum(a.amountMinor), 0) FROM CreditApplication a
            WHERE a.creditNoteId = :noteId AND a.releasedAt IS NULL""")
    long used(@Param("noteId") UUID noteId);

    /** The credit put towards an invoice: the note's number and the amount. */
    @Query("""
            SELECT n.number, a.amountMinor FROM CreditApplication a, CreditNote n
            WHERE n.id = a.creditNoteId AND a.invoiceId = :invoiceId AND a.releasedAt IS NULL
            ORDER BY a.createdAt, a.id""")
    List<Object[]> of(@Param("invoiceId") UUID invoiceId);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE CreditApplication a SET a.releasedAt = :now WHERE a.invoiceId = :invoiceId AND a.releasedAt IS NULL")
    void release(@Param("invoiceId") UUID invoiceId, @Param("now") Instant now);
}
