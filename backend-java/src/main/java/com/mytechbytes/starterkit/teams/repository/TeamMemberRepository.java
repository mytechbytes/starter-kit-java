package com.mytechbytes.starterkit.teams.repository;

import java.util.UUID;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;
import java.util.List;
import java.time.Instant;

import com.mytechbytes.starterkit.teams.entity.TeamMember;
import org.springframework.data.repository.Repository;

public interface TeamMemberRepository extends Repository<TeamMember, UUID> {

    TeamMember saveAndFlush(TeamMember member);

    void flush();

    /** A membership of this team, of an account that is not deleted. */
    @Query(nativeQuery = true, value = """
            SELECT m.* FROM team_members m JOIN users u ON u.id = m.user_id
            WHERE m.id = :memberId AND m.team_id = :teamId AND u.deleted_at IS NULL""")
    Optional<TeamMember> of(@Param("teamId") UUID teamId, @Param("memberId") UUID memberId);

    @Query("SELECT m FROM TeamMember m WHERE m.teamId = :teamId AND m.userId = :userId")
    Optional<TeamMember> ofUser(@Param("teamId") UUID teamId, @Param("userId") UUID userId);

    /** Those in a team, suspended ones included. */
    @Query("SELECT count(m) FROM TeamMember m WHERE m.teamId = :teamId AND m.status <> 'removed'")
    long seats(@Param("teamId") UUID teamId);

    /** The team's open invitations, but for any to one address. */
    @Query("""
            SELECT count(i) FROM TeamInvitation i WHERE i.teamId = :teamId AND i.status = 'pending'
            AND i.expiresAt > :now AND i.email <> :except""")
    long invited(@Param("teamId") UUID teamId, @Param("except") String except, @Param("now") Instant now);

    @Query(nativeQuery = true, value = """
            SELECT EXISTS (
                SELECT 1 FROM team_member_roles mr JOIN team_members m ON m.id = mr.member_id
                WHERE mr.team_id = :teamId AND mr.role_id = :roleId AND m.status <> 'removed')
            OR EXISTS (
                SELECT 1 FROM team_invitations i
                WHERE i.team_id = :teamId AND i.role_id = :roleId AND i.status = 'pending')""")
    boolean roleInUse(@Param("teamId") UUID teamId, @Param("roleId") UUID roleId);

    /** The people who are active in the team with the role. */
    @Query(nativeQuery = true, value = """
            SELECT m.user_id FROM team_member_roles mr JOIN team_members m ON m.id = mr.member_id
            WHERE mr.team_id = :teamId AND mr.role_id = :roleId AND m.status = 'active' ORDER BY m.user_id""")
    List<UUID> holders(@Param("teamId") UUID teamId, @Param("roleId") UUID roleId);
}
