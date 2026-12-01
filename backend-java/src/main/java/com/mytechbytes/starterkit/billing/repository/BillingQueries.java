package com.mytechbytes.starterkit.billing.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.dto.BillingFilter;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/**
 * What billing reads across tables: lists with their names, balances, and the team an invoice is for. Every value goes
 * into a query as a parameter, and every name from a fixed table here.
 */
@Component
public class BillingQueries {

    @PersistenceContext
    private EntityManager database;

    private static NativePage.Rows read(NativePage page, Map<String, String> orders, ListQuery query) {
        return page.read(orders.get(query.sort()), query.descending(), query.pageSize(),
                (query.page() - 1) * query.pageSize());
    }

    /**
     * Holds the team's row until the change ends, so that two changes to a team's money wait for each other. The row:
     * name, deleted, archived, owner's name, owner's address.
     */
    @SuppressWarnings("unchecked")
    public Optional<Object[]> lockTeam(UUID teamId) {
        List<Object[]> found = database.createNativeQuery("""
                SELECT t.name, t.deleted_at IS NOT NULL, t.archived_at IS NOT NULL, COALESCE(p.display_name, ''),
                       COALESCE(u.email, '')
                FROM teams t
                JOIN users u ON u.id = t.owner_user_id
                LEFT JOIN user_profiles p ON p.user_id = u.id
                WHERE t.id = :teamId
                FOR UPDATE OF t""").setParameter("teamId", teamId).getResultList();
        return found.stream().findFirst();
    }

    public String teamName(UUID teamId) {
        return (String) database.createNativeQuery("SELECT name FROM teams WHERE id = :teamId")
                .setParameter("teamId", teamId).getSingleResult();
    }

    /** Invoices. Each row: id, team's name, awaited against it. */
    public NativePage.Rows invoices(BillingFilter filter, LocalDate today, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT i.id AS id, t.name AS team_name,
                           (SELECT COALESCE(sum(p.amount_minor), 0) FROM payments p
                            WHERE p.invoice_id = i.id AND p.kind = 'payment' AND p.status = 'pending') AS pending_minor,
                           i.number, i.team_id, i.status, i.due_on, i.total_minor, i.created_at
                    FROM invoices i
                    JOIN teams t ON t.id = i.team_id
                ) AS invoices""");
        if (filter.teamId() != null) {
            page.where("team_id = :teamId").value("teamId", filter.teamId());
        }
        if (filter.issuedOnly()) {
            page.where("number IS NOT NULL");
        }
        if ("overdue".equals(filter.status())) {
            page.where("status IN ('pending', 'partially_paid') AND due_on < :today").value("today", today);
        } else if (filter.status() != null) {
            page.where("status = :status").value("status", filter.status());
        }
        page.search(filter.search(), "COALESCE(number, '')", "team_name");
        return read(page, Map.of("createdAt", "created_at", "number", "number", "dueOn", "due_on", "total",
                "total_minor", "team", "lower(team_name)"), query);
    }

    /** What an invoice's page says beside the invoice: team's name and what is awaited against it. */
    public Object[] invoiceFacts(UUID invoiceId) {
        return (Object[]) database.createNativeQuery("""
                SELECT t.name,
                       (SELECT COALESCE(sum(p.amount_minor), 0) FROM payments p
                        WHERE p.invoice_id = i.id AND p.kind = 'payment' AND p.status = 'pending')
                FROM invoices i
                JOIN teams t ON t.id = i.team_id
                WHERE i.id = :id""").setParameter("id", invoiceId).getSingleResult();
    }

    /** Payments and refunds. Each row: id, invoice's number, team's name, who recorded it, given back from it. */
    public NativePage.Rows payments(BillingFilter filter, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT p.id AS id, COALESCE(i.number, '') AS invoice_number, t.name AS team_name,
                           COALESCE(a.display_name, '') AS recorded_by,
                           (SELECT COALESCE(sum(f.amount_minor), 0) FROM payments f
                            WHERE f.refunds_payment_id = p.id AND f.status = 'paid') AS refunded_minor,
                           p.invoice_id, p.team_id, p.status, p.kind, p.reference, p.paid_on, p.amount_minor,
                           p.created_at
                    FROM payments p
                    JOIN invoices i ON i.id = p.invoice_id
                    JOIN teams t ON t.id = p.team_id
                    LEFT JOIN user_profiles a ON a.user_id = p.recorded_by
                ) AS payments""");
        if (filter.paymentId() != null) {
            page.where("id = :paymentId").value("paymentId", filter.paymentId());
        }
        if (filter.teamId() != null) {
            page.where("team_id = :teamId").value("teamId", filter.teamId());
        }
        if (filter.invoiceId() != null) {
            page.where("invoice_id = :invoiceId").value("invoiceId", filter.invoiceId());
        }
        if (filter.status() != null) {
            page.where("status = :status").value("status", filter.status());
        }
        if (filter.kind() != null) {
            page.where("kind = :kind").value("kind", filter.kind());
        }
        page.search(filter.search(), "reference", "invoice_number", "team_name");
        return read(page, Map.of("createdAt", "created_at", "paidOn", "paid_on", "amount", "amount_minor", "team",
                "lower(team_name)"), query);
    }

    /** Subscriptions. Each row: id, plan's name, team's name. */
    public NativePage.Rows subscriptions(BillingFilter filter, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT s.id AS id, p.name AS plan_name, t.name AS team_name, s.team_id, s.status, s.period_end,
                           s.created_at
                    FROM subscriptions s
                    JOIN plans p ON p.id = s.plan_id
                    JOIN teams t ON t.id = s.team_id
                ) AS subscriptions""");
        if (filter.teamId() != null) {
            page.where("team_id = :teamId").value("teamId", filter.teamId());
        }
        if (filter.status() != null) {
            page.where("status = :status").value("status", filter.status());
        }
        page.search(filter.search(), "team_name", "plan_name");
        return read(page, Map.of("createdAt", "created_at", "team", "lower(team_name)", "periodEnd", "period_end"),
                query);
    }

    /** Teams that can be billed. Each row: id, name, owner's name, plan's name, subscription. */
    public NativePage.Rows customers(String search, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT t.id AS id, t.name, COALESCE(o.display_name, '') AS owner_name,
                           COALESCE(p.name, '') AS plan_name, s.id AS subscription_id
                    FROM teams t
                    LEFT JOIN user_profiles o ON o.user_id = t.owner_user_id
                    LEFT JOIN subscriptions s ON s.team_id = t.id AND s.status = 'active'
                    LEFT JOIN plans p ON p.id = s.plan_id
                    WHERE t.deleted_at IS NULL AND t.archived_at IS NULL
                ) AS customers""");
        page.search(search, "name", "owner_name");
        return read(page, Map.of("name", "lower(name)"), query);
    }

    /**
     * What a team has of what the core keeps and a plan can limit: members with those invited, roles of its own, and
     * bytes of files.
     */
    public Object[] usage(UUID teamId, java.time.Instant now) {
        return (Object[]) database.createNativeQuery("""
                SELECT (SELECT count(*) FROM team_members WHERE team_id = :teamId AND status <> 'removed')
                           + (SELECT count(*) FROM team_invitations
                              WHERE team_id = :teamId AND status = 'pending' AND expires_at > :now),
                       (SELECT count(*) FROM roles WHERE team_id = :teamId),
                       (SELECT COALESCE(sum(size_bytes), 0) FROM files WHERE team_id = :teamId)""")
                .setParameter("teamId", teamId).setParameter("now", now).getSingleResult();
    }

    /** Requests made with a team's keys in a month. */
    public long requests(UUID teamId, LocalDate month) {
        return ((Number) database.createNativeQuery("""
                SELECT COALESCE(sum(requests), 0) FROM team_api_requests WHERE team_id = :teamId AND month = :month""")
                .setParameter("teamId", teamId).setParameter("month", month).getSingleResult()).longValue();
    }

    /** Counts one more request, unless the month has had {@code most}; null for no limit. */
    public boolean addRequest(UUID teamId, LocalDate month, Integer most) {
        if (most != null && most <= 0) {
            return false;
        }
        var query = database.createNativeQuery("""
                INSERT INTO team_api_requests (team_id, month, requests) VALUES (:teamId, :month, 1)
                ON CONFLICT (team_id, month) DO UPDATE SET requests = team_api_requests.requests + 1
                WHERE team_api_requests.requests < :most
                RETURNING requests""").setParameter("teamId", teamId).setParameter("month", month)
                .setParameter("most", most == null ? Long.MAX_VALUE : most.longValue());
        return !query.getResultList().isEmpty();
    }

    /**
     * What is owed and overdue, and what has been received since a day, by currency; of one team, or of all when null.
     * Each row: currency, outstanding, overdue, received.
     */
    @SuppressWarnings("unchecked")
    public List<Object[]> balances(UUID teamId, LocalDate today, LocalDate since) {
        var ofTeam = teamId == null ? "" : " AND team_id = :teamId";
        var query = database.createNativeQuery("""
                SELECT currency, sum(outstanding), sum(overdue), sum(received)
                FROM (
                    SELECT currency, total_minor - paid_minor - credited_minor AS outstanding,
                           CASE WHEN due_on < :today THEN total_minor - paid_minor - credited_minor ELSE 0 END
                               AS overdue,
                           CAST(0 AS bigint) AS received
                    FROM invoices
                    WHERE status IN ('pending', 'partially_paid')%1$s
                    UNION ALL
                    SELECT currency, 0, 0, CASE WHEN kind = 'payment' THEN amount_minor ELSE -amount_minor END
                    FROM payments
                    WHERE status IN ('paid', 'refunded') AND paid_on >= :since%1$s
                ) AS money
                GROUP BY currency
                ORDER BY currency""".formatted(ofTeam))
                .setParameter("today", today).setParameter("since", since);
        if (teamId != null) {
            query.setParameter("teamId", teamId);
        }
        return query.getResultList();
    }
}
