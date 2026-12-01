package com.mytechbytes.starterkit.teams.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.teams.entity.TeamInvitation;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface TeamInvitationRepository extends Repository<TeamInvitation, UUID> {

    TeamInvitation saveAndFlush(TeamInvitation invitation);

    void flush();

    Optional<TeamInvitation> findById(UUID id);

    @Query("SELECT i FROM TeamInvitation i WHERE i.tokenHash = :hash")
    Optional<TeamInvitation> findByToken(@Param("hash") byte[] hash);

    @Query("SELECT i.teamId FROM TeamInvitation i WHERE i.tokenHash = :hash")
    Optional<UUID> teamOfToken(@Param("hash") byte[] hash);

    @Query("SELECT i.teamId FROM TeamInvitation i WHERE i.id = :id")
    Optional<UUID> teamOf(@Param("id") UUID id);

    @Query("SELECT i.email FROM TeamInvitation i WHERE i.id = :id")
    Optional<String> addressOf(@Param("id") UUID id);

    @Query("SELECT i FROM TeamInvitation i WHERE i.teamId = :teamId AND i.email = :email AND i.status = 'pending'")
    Optional<TeamInvitation> pending(@Param("teamId") UUID teamId, @Param("email") String email);

    /** The invitations waiting for an address, to teams that still stand. */
    @Query("""
            SELECT i FROM TeamInvitation i, Team t WHERE t.id = i.teamId AND t.deletedAt IS NULL
            AND i.email = :email AND i.status = 'pending' ORDER BY i.id DESC""")
    List<TeamInvitation> waitingFor(@Param("email") String email);

    @Query("""
            SELECT i FROM TeamInvitation i
            WHERE i.teamId = :teamId AND i.invitedBy = :inviter AND i.status = 'pending'""")
    List<TeamInvitation> sentBy(@Param("teamId") UUID teamId, @Param("inviter") UUID inviter);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM team_invitations
            WHERE (status <> 'pending' AND COALESCE(responded_at, updated_at) < :before)
               OR (status = 'pending' AND expires_at < :before)""")
    int removeFinished(@Param("before") Instant before);
}
