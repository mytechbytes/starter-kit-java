package com.mytechbytes.starterkit.onboarding.repository;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/** Keeps what was put away, and looks at teams for the lists. */
@Component
public class ChecklistStore {

    @PersistenceContext
    private EntityManager database;

    /** Whether a list is put away: one's own where teamId is null. */
    public boolean dismissed(UUID userId, UUID teamId) {
        var query = database.createNativeQuery("SELECT EXISTS (SELECT 1 FROM onboarding_dismissals "
                + "WHERE user_id = :userId AND team_id " + (teamId == null ? "IS NULL)" : "= :teamId)"))
                .setParameter("userId", userId);
        if (teamId != null) {
            query.setParameter("teamId", teamId);
        }
        return (Boolean) query.getSingleResult();
    }

    /** Puts a list away. Doing it again changes nothing. */
    public void dismiss(UUID userId, UUID teamId) {
        var query = database.createNativeQuery("INSERT INTO onboarding_dismissals (user_id, team_id) VALUES "
                + "(:userId, " + (teamId == null ? "NULL" : ":teamId") + ") ON CONFLICT DO NOTHING")
                .setParameter("userId", userId);
        if (teamId != null) {
            query.setParameter("teamId", teamId);
        }
        query.executeUpdate();
    }

    /** Every list a person put away: team id and when. */
    @SuppressWarnings("unchecked")
    public List<Object[]> dismissals(UUID userId) {
        return database.createNativeQuery("""
                SELECT team_id, dismissed_at FROM onboarding_dismissals WHERE user_id = :userId
                ORDER BY dismissed_at, team_id""").setParameter("userId", userId).getResultList();
    }

    /** Whether the person is an active member of a team that is not their personal one. */
    public boolean inSharedTeam(UUID userId) {
        return (Boolean) database.createNativeQuery("""
                SELECT EXISTS (SELECT 1 FROM team_members m
                    JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL AND NOT t.is_personal
                    WHERE m.user_id = :userId AND m.status = 'active')""")
                .setParameter("userId", userId).getSingleResult();
    }

    /** What a team's steps are judged by. Row: personal, archived, described, has a logo, has others, has invited. */
    public Object[] team(UUID teamId) {
        return (Object[]) database.createNativeQuery("""
                SELECT t.is_personal, t.archived_at IS NOT NULL, COALESCE(btrim(t.description), '') <> '',
                       t.logo_file_id IS NOT NULL,
                       EXISTS (SELECT 1 FROM team_members m WHERE m.team_id = t.id AND m.status <> 'removed'
                               AND m.user_id IS DISTINCT FROM t.owner_user_id),
                       EXISTS (SELECT 1 FROM team_invitations i WHERE i.team_id = t.id)
                FROM teams t WHERE t.id = :teamId AND t.deleted_at IS NULL""")
                .setParameter("teamId", teamId).getSingleResult();
    }
}
