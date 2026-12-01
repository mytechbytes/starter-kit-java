package com.mytechbytes.starterkit.search.repository;

import com.mytechbytes.starterkit.common.list.RecordSearch;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

/**
 * Looks things up by what they are called. Where a method takes teams, nothing outside them is returned. What begins
 * with the words comes first, then the rest, each by name.
 */
@Component
public class Lookups {

    @PersistenceContext
    private EntityManager database;

    private List<Object[]> find(String query, String name, String words, List<UUID> teams, int most,
            String... columns) {
        var within = query.contains(" AS people") ? "TRUE" : "id IN (:teams)";
        return RecordSearch.find(database, query, within, name, words, teams, most, columns);
    }

    /** Anyone: id, name, address, number. */
    public List<Object[]> people(String words, int most) {
        return find("""
                SELECT * FROM (
                    SELECT u.id AS id, p.display_name AS name, COALESCE(u.email, '') AS email,
                           COALESCE(u.phone, '') AS phone
                    FROM users u JOIN user_profiles p ON p.user_id = u.id WHERE u.deleted_at IS NULL
                ) AS people""", "name", words, null, most, "name", "email", "phone");
    }

    /**
     * Members of the teams: id, name, address, team id, membership id, team name. A person in several is returned once,
     * with the first of them by name. Telephone numbers are not searched: a team's list does not show them.
     */
    public List<Object[]> members(String words, List<UUID> teams, int most) {
        return find("""
                SELECT * FROM (
                    SELECT DISTINCT ON (u.id) u.id AS id, p.display_name AS name, COALESCE(u.email, '') AS email,
                           t.id AS team_id, m.id AS member_id, t.name AS team_name
                    FROM team_members m
                    JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
                    JOIN users u ON u.id = m.user_id AND u.deleted_at IS NULL
                    JOIN user_profiles p ON p.user_id = u.id
                    WHERE m.team_id IN (:teams) AND m.status <> 'removed'
                    ORDER BY u.id, t.is_personal, lower(t.name), t.id
                ) AS people""", "name", words, teams, most, "name", "email");
    }

    private static final String TEAMS = """
            SELECT * FROM (
                SELECT t.id AS id, t.name, COALESCE(o.display_name, '') AS owner_name,
                       COALESCE(u.email, '') AS owner_email, t.is_personal, t.archived_at IS NOT NULL AS archived
                FROM teams t
                LEFT JOIN users u ON u.id = t.owner_user_id
                LEFT JOIN user_profiles o ON o.user_id = t.owner_user_id
                WHERE t.deleted_at IS NULL
            ) AS teams""";

    /** Any team, by name or owner: id, name, owner's name, owner's address, personal, archived. */
    public List<Object[]> teams(String words, int most) {
        return find(TEAMS, "name", words, null, most, "name", "owner_name", "owner_email");
    }

    /** The teams named, by name, as one's own list of teams. */
    public List<Object[]> teamsAmong(String words, List<UUID> teams, int most) {
        return find(TEAMS, "name", words, teams, most, "name");
    }
}
