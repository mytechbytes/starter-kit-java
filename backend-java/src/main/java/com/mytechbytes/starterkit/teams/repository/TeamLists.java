package com.mytechbytes.starterkit.teams.repository;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import com.mytechbytes.starterkit.common.list.NativePage;

/** The lists of teams, their people and their invitations. */
@Component
public class TeamLists {

    @PersistenceContext
    private EntityManager database;

    private static String order(java.util.Map<String, String> orders, String sort, String otherwise) {
        return orders.getOrDefault(sort, otherwise);
    }

    /**
     * The teams a person is an active member of; one alone where teamId is given. Each row: id, name, slug,
     * description, owner id, personal, logo, archived, created, membership id, joined, role id, role name, owner's name,
     * active members.
     */
    public NativePage.Rows summaries(UUID userId, UUID teamId, String search, String status, String sort,
            boolean descending, int limit, int offset) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT t.id AS id, t.name, t.slug, t.description, t.owner_user_id, t.is_personal, t.logo_file_id,
                           t.archived_at, t.created_at, m.id AS member_id, m.joined_at, mr.role_id,
                           COALESCE(ro.name, '') AS role_name, COALESCE(op.display_name, '') AS owner_name,
                           (SELECT count(*) FROM team_members c JOIN users cu ON cu.id = c.user_id
                            WHERE c.team_id = t.id AND c.status = 'active' AND cu.deleted_at IS NULL) AS members
                    FROM team_members m
                    JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
                    LEFT JOIN team_member_roles mr ON mr.member_id = m.id
                    LEFT JOIN roles ro ON ro.id = mr.role_id
                    LEFT JOIN user_profiles op ON op.user_id = t.owner_user_id
                    WHERE m.user_id = :userId AND m.status = 'active'
                ) AS mine""").value("userId", userId);
        if (teamId != null) {
            page.where("id = :teamId").value("teamId", teamId);
        }
        page.search(search, "name", "COALESCE(description, '')");
        if ("active".equals(status)) {
            page.where("archived_at IS NULL");
        } else if ("archived".equals(status)) {
            page.where("archived_at IS NOT NULL");
        }
        return page.read(order(java.util.Map.of("createdAt", "created_at"), sort, "lower(name)"), descending, limit,
                offset);
    }

    /**
     * A team's members and open invitations together. Each row: id, is an invitation, user id, name, email, picture,
     * status, role id, role name, is the owner, joined, expires, suspended, removed, added by, last active.
     */
    public NativePage.Rows people(UUID teamId, UUID memberId, String search, String status, UUID roleId, String sort,
            boolean descending, int limit, int offset) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT m.id AS id, false AS invitation, m.user_id, p.display_name AS name, u.email,
                           p.avatar_file_id, m.status, mr.role_id, COALESCE(ro.name, '') AS role_name,
                           t.owner_user_id = m.user_id AS is_owner, m.joined_at,
                           CAST(NULL AS timestamptz) AS expires_at, m.suspended_at, m.removed_at,
                           COALESCE(a.display_name, '') AS added_by, u.last_active_at
                    FROM team_members m
                    JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
                    JOIN users u ON u.id = m.user_id AND u.deleted_at IS NULL
                    JOIN user_profiles p ON p.user_id = u.id
                    LEFT JOIN team_member_roles mr ON mr.member_id = m.id
                    LEFT JOIN roles ro ON ro.id = mr.role_id
                    LEFT JOIN user_profiles a ON a.user_id = m.added_by
                    WHERE m.team_id = :teamId
                    UNION ALL
                    SELECT i.id, true, CAST(NULL AS uuid), '', i.email, CAST(NULL AS uuid),
                           CASE WHEN i.expires_at <= now() THEN 'expired' ELSE 'invited' END, i.role_id,
                           COALESCE(ro.name, ''), false, CAST(NULL AS timestamptz), i.expires_at,
                           CAST(NULL AS timestamptz), CAST(NULL AS timestamptz), COALESCE(a.display_name, ''),
                           CAST(NULL AS timestamptz)
                    FROM team_invitations i
                    JOIN teams t ON t.id = i.team_id AND t.deleted_at IS NULL
                    LEFT JOIN roles ro ON ro.id = i.role_id
                    LEFT JOIN user_profiles a ON a.user_id = i.invited_by
                    WHERE i.team_id = :teamId AND i.status = 'pending'
                ) AS people""").value("teamId", teamId);
        if (memberId != null) {
            // A membership is asked for by its own id; an invitation is never one.
            page.where("id = :memberId").where("NOT invitation").value("memberId", memberId);
        } else if (status == null || status.isEmpty()) {
            page.where("status <> 'removed'");
        } else {
            page.where("status = :status").value("status", status);
        }
        if (roleId != null) {
            page.where("role_id = :roleId").value("roleId", roleId);
        }
        // An invitation has no name, so its address stands for one.
        page.search(search, "name", "COALESCE(email, '')");
        var name = "lower(COALESCE(NULLIF(name, ''), email))";
        return page.read(order(java.util.Map.of("role", "lower(role_name)", "status", "status", "joinedAt",
                "joined_at"), sort, name), descending, limit, offset);
    }

    /**
     * A team's invitations, answered ones included. Each row: id, email, role id, role name, standing, who sent it,
     * expires, times sent, last sent, answered, made.
     */
    public NativePage.Rows invitations(UUID teamId, UUID invitationId, String search, String status, UUID roleId,
            String sort, boolean descending, int limit, int offset) {
        var page = new NativePage(database, """
                SELECT * FROM (
                    SELECT i.id AS id, i.email, i.role_id, COALESCE(ro.name, '') AS role_name,
                           CASE WHEN i.status = 'pending' AND i.expires_at <= now() THEN 'expired' ELSE i.status END
                               AS standing,
                           COALESCE(a.display_name, '') AS invited_name, i.expires_at, i.sent_count, i.last_sent_at,
                           i.responded_at, i.created_at
                    FROM team_invitations i
                    JOIN teams t ON t.id = i.team_id AND t.deleted_at IS NULL
                    LEFT JOIN roles ro ON ro.id = i.role_id
                    LEFT JOIN user_profiles a ON a.user_id = i.invited_by
                    WHERE i.team_id = :teamId
                ) AS invitations""").value("teamId", teamId);
        if (invitationId != null) {
            page.where("id = :invitationId").value("invitationId", invitationId);
        }
        if (status != null && !status.isEmpty()) {
            page.where("standing = :status").value("status", status);
        }
        if (roleId != null) {
            page.where("role_id = :roleId").value("roleId", roleId);
        }
        page.search(search, "email");
        return page.read(order(java.util.Map.of("email", "email", "expiresAt", "expires_at", "status", "standing"),
                sort, "created_at"), descending, limit, offset);
    }
}
