package com.mytechbytes.starterkit.admin.repository;

import java.util.stream.Collectors;
import java.util.TreeMap;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AuditFilter;
import com.mytechbytes.starterkit.admin.dto.RecordNames;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/**
 * What administrators look at, read across the modules' tables in one place. Nothing here changes anything. Every value
 * goes into a query as a parameter, and every name from a fixed table here.
 */
@Component
public class AdminLists {

    @PersistenceContext
    private EntityManager database;

    private final List<RecordNames> modules;

    AdminLists(List<RecordNames> modules) {
        this.modules = modules;
    }

    /** The audit log's query, naming each kind of target a module keeps. */
    private String entryQuery() {
        var named = new TreeMap<String, String>();
        modules.forEach(module -> named.putAll(module.targetNames()));
        return ENTRY_QUERY.replace("/*modules*/", named.entrySet().stream()
                .map(target -> "WHEN '" + target.getKey() + "' THEN (" + target.getValue() + ")")
                .collect(Collectors.joining(" ")));
    }

    /** The list of teams, naming each one's plan where a module keeps plans. */
    private String teamQuery() {
        var plan = modules.stream().flatMap(module -> module.teamPlan().stream()).findFirst()
                .map(query -> "COALESCE((" + query + "), '')").orElse("CAST('' AS text)");
        return TEAM_QUERY.replace("/*plan*/", plan);
    }

    private static NativePage.Rows read(NativePage page, Map<String, String> orders, ListQuery query) {
        return page.read(orders.get(query.sort()), query.descending(), query.pageSize(),
                (query.page() - 1) * query.pageSize());
    }

    /**
     * Accounts with the platform role each holds. Each row: id, email, verified, phone, status, last active, created,
     * name, job title, picture, role id, role name.
     */
    public NativePage.Rows people(String search, String status, UUID roleId, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT u.id AS id, u.email, u.email_verified_at, u.phone, u.status, u.last_active_at, u.created_at,
                           p.display_name, p.designation, p.avatar_file_id, r.id AS role_id,
                           COALESCE(r.name, '') AS role_name
                    FROM users u
                    JOIN user_profiles p ON p.user_id = u.id
                    LEFT JOIN user_roles ur ON ur.user_id = u.id
                    LEFT JOIN roles r ON r.id = ur.role_id
                    WHERE u.deleted_at IS NULL
                ) AS people""");
        if (status != null) {
            page.where("status = :status").value("status", status);
        }
        if (roleId != null) {
            page.where("role_id = :roleId").value("roleId", roleId);
        }
        page.search(search, "display_name", "COALESCE(email, '')", "COALESCE(phone, '')");
        return read(page, Map.of("name", "lower(display_name)", "email", "lower(email)", "roleName",
                "lower(role_name)", "status", "status", "lastActiveAt", "last_active_at", "createdAt", "created_at"),
                query);
    }

    // A target is named from the table of its kind. A deleted team or account keeps its row, so most can still be
    // named.
    private static final String ENTRY_QUERY = """
            SELECT * FROM (
                SELECT a.id AS id, a.created_at, a.category, a.action, a.actor_user_id,
                       COALESCE(actor.display_name, '') AS actor_name, COALESCE(au.email, '') AS actor_email,
                       a.target_type, a.target_id,
                       COALESCE(CASE a.target_type
                           WHEN 'user' THEN (SELECT display_name FROM user_profiles WHERE user_id = a.target_id)
                           WHEN 'team' THEN (SELECT name FROM teams WHERE id = a.target_id)
                           WHEN 'role' THEN (SELECT name FROM roles WHERE id = a.target_id)
                           /*modules*/
                       END, '') AS target_name,
                       a.team_id, COALESCE(t.name, '') AS team_name, COALESCE(host(a.ip), '') AS ip,
                       COALESCE(a.user_agent, '') AS user_agent, CAST(a.metadata AS text) AS metadata
                FROM audit_logs a
                LEFT JOIN users au ON au.id = a.actor_user_id
                LEFT JOIN user_profiles actor ON actor.user_id = a.actor_user_id
                LEFT JOIN teams t ON t.id = a.team_id
            ) AS entries""";

    /**
     * Entries of the audit log. Each row: id, at, category, action, actor id, actor's name, actor's address, target
     * type, target id, target's name, team id, team's name, address, browser, details.
     */
    public NativePage.Rows entries(AuditFilter filter, boolean descending, int limit, int offset) {
        var page = new NativePage(database, entryQuery());
        if (filter.category() != null) {
            page.where("category = :category").value("category", filter.category());
        }
        if (filter.actorId() != null) {
            page.where("actor_user_id = :actorId").value("actorId", filter.actorId());
        }
        if (filter.teamId() != null) {
            page.where("team_id = :teamId").value("teamId", filter.teamId());
        }
        if (filter.userId() != null) {
            page.where("(actor_user_id = :userId OR (target_type = 'user' AND target_id = :userId))")
                    .value("userId", filter.userId());
        }
        if (filter.from() != null) {
            page.where("created_at >= :from").value("from", filter.from());
        }
        if (filter.before() != null) {
            page.where("created_at < :before").value("before", filter.before());
        }
        if (!filter.without().isEmpty()) {
            page.where("action NOT IN (:without)").value("without", filter.without());
        }
        page.search(filter.search(), "action", "actor_name", "actor_email", "target_name", "team_name");
        return page.read("created_at", descending, limit, offset);
    }

    /**
     * A person's places in teams. Each row: membership id, team id, team name, role name, standing, owner, personal,
     * joined, archived.
     */
    @SuppressWarnings("unchecked")
    public List<Object[]> memberships(UUID userId) {
        return database.createNativeQuery("""
                SELECT m.id, t.id AS team_id, t.name, COALESCE(ro.name, '') AS role_name, m.status,
                       t.owner_user_id = m.user_id AS is_owner, t.is_personal, m.joined_at, t.archived_at
                FROM team_members m
                JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
                LEFT JOIN team_member_roles mr ON mr.member_id = m.id
                LEFT JOIN roles ro ON ro.id = mr.role_id
                WHERE m.user_id = :userId AND m.status <> 'removed'
                ORDER BY t.is_personal DESC, lower(t.name), t.id""").setParameter("userId", userId).getResultList();
    }

    private static final String TEAM_QUERY = """
                SELECT * FROM (
                SELECT t.id AS id, t.name, COALESCE(t.description, '') AS description, t.owner_user_id,
                       COALESCE(o.display_name, '') AS owner_name, COALESCE(u.email, '') AS owner_email,
                       (SELECT count(*) FROM team_members m WHERE m.team_id = t.id AND m.status = 'active')
                           AS members,
                       t.is_personal,
                       /*plan*/ AS plan_name,
                       t.archived_at, t.created_at
                FROM teams t
                LEFT JOIN users u ON u.id = t.owner_user_id
                LEFT JOIN user_profiles o ON o.user_id = t.owner_user_id
                WHERE t.deleted_at IS NULL
            ) AS teams""";

    /**
     * Teams. Each row: id, name, description, owner id, owner's name, owner's address, members, personal, plan,
     * archived, made.
     */
    public NativePage.Rows teams(UUID teamId, String search, String status, ListQuery query) {
        var page = new NativePage(database, teamQuery());
        if (teamId != null) {
            page.where("id = :teamId").value("teamId", teamId);
        }
        if ("active".equals(status)) {
            page.where("archived_at IS NULL");
        } else if ("archived".equals(status)) {
            page.where("archived_at IS NOT NULL");
        }
        page.search(search, "name", "owner_name", "owner_email");
        return read(page, Map.of("name", "lower(name)", "members", "members", "createdAt", "created_at"), query);
    }

    /**
     * Who has a platform role, or if team is true the memberships of teams. Each row: id, user id, name, address,
     * standing, team id, team name, membership id.
     */
    public NativePage.Rows holders(boolean team, UUID roleId, UUID teamId, String search, ListQuery query) {
        var text = team ? """
                SELECT * FROM (
                    SELECT m.id AS id, u.id AS user_id, p.display_name AS name, u.email, m.status, t.id AS team_id,
                           t.name AS team_name, m.id AS member_id, mr.role_id
                    FROM team_members m
                    JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
                    JOIN users u ON u.id = m.user_id AND u.deleted_at IS NULL
                    JOIN user_profiles p ON p.user_id = u.id
                    LEFT JOIN team_member_roles mr ON mr.member_id = m.id
                    WHERE m.status <> 'removed'
                ) AS holders""" : """
                SELECT * FROM (
                    SELECT u.id AS id, u.id AS user_id, p.display_name AS name, u.email, u.status,
                           CAST(NULL AS uuid) AS team_id, '' AS team_name, CAST(NULL AS uuid) AS member_id, ur.role_id
                    FROM user_roles ur
                    JOIN users u ON u.id = ur.user_id AND u.deleted_at IS NULL
                    JOIN user_profiles p ON p.user_id = u.id
                ) AS holders""";
        var page = new NativePage(database, text);
        if (roleId != null) {
            page.where("role_id = :roleId").value("roleId", roleId);
        }
        if (teamId != null) {
            page.where("team_id = :teamId").value("teamId", teamId);
        }
        page.search(search, "name", "COALESCE(email, '')", "team_name");
        return read(page, Map.of("name", "lower(name)", "team", "lower(team_name)"), query);
    }

    /**
     * The latest invitation of an account and its confirmations. Row: address confirmed, number confirmed, added by,
     * invited, expires if still open, accepted.
     */
    @SuppressWarnings("unchecked")
    public Object[] invitation(UUID userId) {
        return (Object[]) database.createNativeQuery("""
                SELECT u.email_verified_at, u.phone_verified_at, COALESCE(adder.display_name, '') AS added_by,
                       i.created_at,
                       CASE WHEN i.accepted_at IS NULL AND i.revoked_at IS NULL THEN i.expires_at END AS expires_at,
                       i.accepted_at
                FROM users u
                LEFT JOIN LATERAL (
                    SELECT invited_by, created_at, expires_at, accepted_at, revoked_at FROM user_invitations
                    WHERE user_id = u.id ORDER BY created_at DESC, id DESC LIMIT 1
                ) i ON true
                LEFT JOIN user_profiles adder ON adder.user_id = i.invited_by
                WHERE u.id = :userId""").setParameter("userId", userId).getSingleResult();
    }

    /** How a person first signed in: method and moment. */
    @SuppressWarnings("unchecked")
    public List<Object[]> firstSignIn(UUID userId) {
        return database.createNativeQuery("""
                SELECT method, created_at FROM login_history WHERE user_id = :userId AND success
                ORDER BY created_at, id LIMIT 1""").setParameter("userId", userId).getResultList();
    }

    /** Row: accounts, used since, teams that are not personal, invitations waiting. */
    public Object[] counts(Instant since) {
        return (Object[]) database.createNativeQuery("""
                SELECT (SELECT count(*) FROM users WHERE deleted_at IS NULL),
                       (SELECT count(*) FROM users WHERE deleted_at IS NULL AND status = 'active'
                        AND last_active_at >= :since),
                       (SELECT count(*) FROM teams WHERE deleted_at IS NULL AND NOT is_personal),
                       (SELECT count(*) FROM team_invitations i JOIN teams t ON t.id = i.team_id
                        AND t.deleted_at IS NULL WHERE i.status = 'pending' AND i.expires_at > now())
                     + (SELECT count(*) FROM user_invitations i JOIN users u ON u.id = i.user_id
                        AND u.deleted_at IS NULL
                        WHERE i.accepted_at IS NULL AND i.revoked_at IS NULL AND i.expires_at > now())""")
                .setParameter("since", since).getSingleResult();
    }

    /** What is counted by the day. */
    public enum Counted {
        ACCOUNTS("users WHERE deleted_at IS NULL"),
        TEAMS("teams WHERE deleted_at IS NULL AND NOT is_personal"),
        SIGN_INS("login_history WHERE success");

        private final String from;

        Counted(String from) {
            this.from = from;
        }
    }

    /** By the UTC day, from a moment on: the day as text and how many. */
    @SuppressWarnings("unchecked")
    public Map<String, Long> byDay(Counted what, Instant since) {
        var rows = (List<Object[]>) database.createNativeQuery("""
                SELECT CAST(CAST(created_at AT TIME ZONE 'UTC' AS date) AS text) AS day, count(*)
                FROM %s AND created_at >= :since GROUP BY day ORDER BY day""".formatted(what.from))
                .setParameter("since", since).getResultList();
        var out = new LinkedHashMap<String, Long>();
        rows.forEach(row -> out.put((String) row[0], ((Number) row[1]).longValue()));
        return out;
    }

    /** The teams with the most active members: id, name, members. */
    @SuppressWarnings("unchecked")
    public List<Object[]> largestTeams(int most) {
        return database.createNativeQuery("""
                SELECT t.id, t.name, count(m.id) AS members
                FROM teams t JOIN team_members m ON m.team_id = t.id AND m.status = 'active'
                WHERE t.deleted_at IS NULL AND NOT t.is_personal
                GROUP BY t.id, t.name ORDER BY members DESC, lower(t.name), t.id""")
                .setMaxResults(most).getResultList();
    }

    /** Row: messages due more than five minutes ago, and given up in the last day. */
    public Object[] deliveryState() {
        return (Object[]) database.createNativeQuery("""
                SELECT count(*) FILTER (WHERE status IN ('pending', 'sending')
                                        AND next_attempt_at < now() - interval '5 minutes'),
                       count(*) FILTER (WHERE status = 'failed' AND updated_at > now() - interval '1 day')
                FROM notification_deliveries WHERE status IN ('pending', 'sending', 'failed')""").getSingleResult();
    }

    /**
     * Accounts deleted and not yet erased. Each row: id, name, address, number, role name, standing, deleted.
     */
    public NativePage.Rows deletedAccounts(String search, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT u.id AS id, p.display_name, u.email, u.phone, COALESCE(r.name, '') AS role_name, u.status,
                           u.deleted_at
                    FROM users u
                    JOIN user_profiles p ON p.user_id = u.id
                    LEFT JOIN user_roles ur ON ur.user_id = u.id
                    LEFT JOIN roles r ON r.id = ur.role_id
                    WHERE u.deleted_at IS NOT NULL AND u.erased_at IS NULL
                ) AS deleted""");
        page.search(search, "display_name", "COALESCE(email, '')", "COALESCE(phone, '')");
        return read(page, Map.of("deletedAt", "deleted_at", "name", "lower(display_name)"), query);
    }

    /** Deleted teams, personal ones left out. Each row: id, name, owner's name, members, deleted, restorable. */
    public NativePage.Rows deletedTeams(String search, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT t.id AS id, t.name, COALESCE(p.display_name, '') AS owner_name,
                           (SELECT count(*) FROM team_members m
                            JOIN users mu ON mu.id = m.user_id AND mu.deleted_at IS NULL
                            WHERE m.team_id = t.id AND m.status <> 'removed') AS members,
                           t.deleted_at, u.deleted_at IS NULL AS restorable
                    FROM teams t
                    JOIN users u ON u.id = t.owner_user_id
                    LEFT JOIN user_profiles p ON p.user_id = t.owner_user_id
                    WHERE t.deleted_at IS NOT NULL AND NOT t.is_personal
                ) AS deleted_teams""");
        page.search(search, "name", "owner_name");
        return read(page, Map.of("deletedAt", "deleted_at", "name", "lower(name)"), query);
    }

    /**
     * Messages sent or to be sent. Each row: id, made, channel, destination, event, person's name, person, status,
     * attempts, last error, sent.
     */
    public NativePage.Rows deliveries(String search, String status, String channel, ListQuery query) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT d.id AS id, d.created_at, d.channel, d.destination, d.event_type,
                           COALESCE(p.display_name, '') AS user_name, d.user_id, d.status, d.attempts,
                           COALESCE(d.last_error, '') AS last_error, d.sent_at
                    FROM notification_deliveries d
                    LEFT JOIN user_profiles p ON p.user_id = d.user_id
                ) AS deliveries""");
        if (status != null) {
            page.where("status = :status").value("status", status);
        }
        if (channel != null) {
            page.where("channel = :channel").value("channel", channel);
        }
        page.search(search, "destination", "user_name", "event_type");
        return read(page, Map.of("createdAt", "created_at"), query);
    }
}
