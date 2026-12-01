package com.mytechbytes.starterkit.billing.repository;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.CreditNote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CreditNoteRepository extends JpaRepository<CreditNote, UUID> {

    @Query(nativeQuery = true, value = """
            INSERT INTO credit_note_sequences (year, last_number) VALUES (:year, 1)
            ON CONFLICT (year) DO UPDATE SET last_number = credit_note_sequences.last_number + 1
            RETURNING last_number""")
    int nextNumber(@Param("year") int year);

    @Query("SELECT n FROM CreditNote n WHERE n.invoiceId = :invoiceId ORDER BY n.createdAt, n.number")
    List<CreditNote> of(@Param("invoiceId") UUID invoiceId);

    /** How much of an invoice has been taken back already. */
    @Query("SELECT coalesce(sum(n.totalMinor), 0) FROM CreditNote n WHERE n.invoiceId = :invoiceId")
    long notedAgainst(@Param("invoiceId") UUID invoiceId);

    /** A team's notes with something left to spend in a currency, oldest first. */
    @Query("""
            SELECT n FROM CreditNote n WHERE n.teamId = :teamId AND n.currency = :currency AND n.balanceMinor > (
                SELECT coalesce(sum(a.amountMinor), 0) FROM CreditApplication a
                WHERE a.creditNoteId = n.id AND a.releasedAt IS NULL)
            ORDER BY n.createdAt, n.number""")
    List<CreditNote> withCredit(@Param("teamId") UUID teamId, @Param("currency") String currency);

    /** What a team has left to spend, by currency: currency and amount. */
    @Query(nativeQuery = true, value = """
            SELECT currency, sum(left_over) FROM (
                SELECT n.currency, n.balance_minor - COALESCE((SELECT sum(a.amount_minor) FROM credit_applications a
                    WHERE a.credit_note_id = n.id AND a.released_at IS NULL), 0) AS left_over
                FROM credit_notes n WHERE n.team_id = :teamId
            ) AS credit
            GROUP BY currency
            HAVING sum(left_over) > 0
            ORDER BY currency""")
    List<Object[]> credits(@Param("teamId") UUID teamId);
}
