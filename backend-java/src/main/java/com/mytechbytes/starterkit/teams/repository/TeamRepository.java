package com.mytechbytes.starterkit.teams.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.teams.entity.Team;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface TeamRepository extends Repository<Team, UUID> {

    Team saveAndFlush(Team team);

    Optional<Team> findById(UUID id);

    /** A team that stands, held until the transaction ends: changes to it happen one after another. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Team t WHERE t.id = :id AND t.deletedAt IS NULL")
    Optional<Team> lock(@Param("id") UUID id);

    /** A deleted team, held until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Team t WHERE t.id = :id AND t.deletedAt IS NOT NULL AND t.personal = false")
    Optional<Team> lockDeleted(@Param("id") UUID id);

    /** The members of a team, not removed, whose role was taken from them. */
    @Query(nativeQuery = true, value = """
            SELECT m.id FROM team_members m JOIN users u ON u.id = m.user_id AND u.deleted_at IS NULL
            WHERE m.team_id = :teamId AND m.status <> 'removed'
              AND NOT EXISTS (SELECT 1 FROM team_member_roles mr WHERE mr.member_id = m.id)""")
    List<UUID> withoutRole(@Param("teamId") UUID teamId);

    @Query("""
            SELECT count(a) > 0 FROM TeamMember a, TeamMember b, Team t
            WHERE b.teamId = a.teamId AND t.id = a.teamId AND t.deletedAt IS NULL
            AND a.userId = :first AND b.userId = :second AND a.status = 'active' AND b.status = 'active'""")
    boolean share(@Param("first") UUID first, @Param("second") UUID second);

    /** When each of a person's active memberships began: the membership's id and the moment. */
    @Query("SELECT m.id, m.joinedAt FROM TeamMember m WHERE m.userId = :userId AND m.status = 'active'")
    List<Object[]> joined(@Param("userId") UUID userId);

    void flush();

    /** Held until the transaction ends, so that nobody joins a team while its owner leaves. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Team t WHERE t.ownerUserId = :ownerId AND t.deletedAt IS NULL ORDER BY t.id")
    List<Team> lockOwnedBy(@Param("ownerId") UUID ownerId);

    @Query(nativeQuery = true, value = """
            SELECT EXISTS (SELECT 1 FROM team_members m JOIN users u ON u.id = m.user_id
            WHERE m.team_id = :teamId AND m.user_id <> :userId AND m.status <> 'removed' AND u.deleted_at IS NULL)""")
    boolean hasOtherMembers(@Param("teamId") UUID teamId, @Param("userId") UUID userId);

    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE team_invitations SET status = 'cancelled', responded_at = now()
            WHERE (team_id = :teamId OR invited_by = :userId) AND status = 'pending'""")
    void cancelInvitations(@Param("teamId") UUID teamId, @Param("userId") UUID userId);

    /** An invitation holds the address it was sent to, which goes when its owner's account does. */
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM team_invitations i USING users u WHERE u.id = :userId AND i.email = lower(u.email)""")
    void deleteInvitationsTo(@Param("userId") UUID userId);

    @Modifying
    @Query("""
            UPDATE TeamMember m SET m.status = 'removed', m.removedAt = :now
            WHERE m.userId = :userId AND m.status <> 'removed'""")
    void removeMemberships(@Param("userId") UUID userId, @Param("now") Instant now);

    @Query("SELECT count(t) > 0 FROM Team t WHERE t.slug = :slug AND t.deletedAt IS NULL")
    boolean slugTaken(@Param("slug") String slug);

    @Query("SELECT count(m) > 0 FROM TeamMember m WHERE m.teamId = :teamId AND m.userId = :userId")
    boolean anyMembership(@Param("teamId") UUID teamId, @Param("userId") UUID userId);

    @Query("SELECT t.id FROM Team t WHERE t.ownerUserId = :ownerId AND t.name = :name AND t.deletedAt IS NULL")
    List<UUID> ownedCalled(@Param("ownerId") UUID ownerId, @Param("name") String name);

    /**
     * The teams a person is an active member of: their own first, then by name. Each row is the membership's id, the
     * team's id, name, slug, whether it is personal, its logo and when it was archived.
     */
    @Query("""
            SELECT m.id, t.id, t.name, t.slug, t.personal, t.logoFileId, t.archivedAt FROM TeamMember m, Team t
            WHERE t.id = m.teamId AND m.userId = :userId AND m.status = 'active' AND t.deletedAt IS NULL
            ORDER BY t.personal DESC, lower(t.name), t.id""")
    List<Object[]> membershipsOf(@Param("userId") UUID userId);
}
