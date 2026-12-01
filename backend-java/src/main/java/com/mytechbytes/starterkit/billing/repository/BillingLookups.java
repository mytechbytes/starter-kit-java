package com.mytechbytes.starterkit.billing.repository;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.common.list.RecordSearch;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/** Looks at billing's records from outside it: the dashboard's figures and search. */
@Component
public class BillingLookups {

    private static final String INVOICES = """
            SELECT * FROM (
                SELECT i.id AS id, i.number, i.team_id, t.name AS team_name, i.status, i.total_minor, i.currency
                FROM invoices i JOIN teams t ON t.id = i.team_id
            ) AS invoices""";

    @PersistenceContext
    private EntityManager database;

    /** Money by currency, the busiest first. Each row: currency, received, awaited, given back. */
    @SuppressWarnings("unchecked")
    public List<Object[]> money() {
        return database.createNativeQuery("""
                SELECT currency,
                       COALESCE(sum(CASE WHEN status IN ('paid', 'refunded')
                           THEN CASE kind WHEN 'payment' THEN amount_minor ELSE -amount_minor END END), 0),
                       COALESCE(sum(amount_minor) FILTER (WHERE kind = 'payment' AND status = 'pending'), 0),
                       COALESCE(sum(amount_minor) FILTER (WHERE kind = 'refund' AND status = 'paid'), 0)
                FROM payments
                GROUP BY currency
                ORDER BY count(*) DESC, currency""").getResultList();
    }

    /**
     * Invoices by number or team, of all teams when {@code teams} is null, and otherwise only the issued ones of those:
     * a team sees an invoice once it is issued. Each row: id, number, team id, team's name, standing, total, currency.
     */
    public List<Object[]> invoices(String words, List<UUID> teams, int most) {
        return RecordSearch.find(database, INVOICES, "team_id IN (:teams) AND number IS NOT NULL",
                "COALESCE(number, '')", words, teams, most, "COALESCE(number, '')", "team_name");
    }
}
