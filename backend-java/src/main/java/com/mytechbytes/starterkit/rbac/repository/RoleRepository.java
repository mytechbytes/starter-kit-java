package com.mytechbytes.starterkit.rbac.repository;

import org.springframework.data.jpa.repository.Modifying;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.rbac.entity.Role;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RoleRepository extends Repository<Role, UUID> {

    Optional<Role> findById(UUID id);

    Optional<Role> findByKey(String key);

    /** The role the person holds in each team they are an active member of: team id and role. */
    @Query("""
            SELECT m.teamId, r FROM TeamMemberRole m, Role r
            WHERE r.id = m.roleId AND m.memberId IN :members""")
    List<Object[]> rolesOfMembers(@Param("members") List<UUID> members);


    Role saveAndFlush(Role role);

    /**
     * The roles a team may use: the shared ones, the most able first, then its own by name. Each row: id, team id,
     * name, description, system, locked, and how many in this team hold it.
     */
    @Query(nativeQuery = true, value = """
            SELECT r.id, r.team_id, r.name, r.description, r.is_system, r.is_locked,
                   (SELECT count(*) FROM team_member_roles mr JOIN team_members m ON m.id = mr.member_id
                    JOIN users u ON u.id = m.user_id
                    WHERE mr.role_id = r.id AND mr.team_id = :teamId AND m.status <> 'removed'
                      AND u.deleted_at IS NULL)
            FROM roles r WHERE r.scope = 'team' AND (r.team_id IS NULL OR r.team_id = :teamId)
            ORDER BY r.team_id IS NOT NULL,
                     CASE WHEN r.team_id IS NULL
                          THEN (SELECT count(*) FROM role_permissions rp WHERE rp.role_id = r.id) END DESC,
                     lower(r.name), r.id""")
    List<Object[]> usableBy(@Param("teamId") UUID teamId);

    /** What each of those roles holds: role id and permission, such as "team:teams.team.read". */
    @Query(nativeQuery = true, value = """
            SELECT rp.role_id, p.scope || ':' || p.module || '.' || p.resource || '.' || p.action
            FROM roles r JOIN role_permissions rp ON rp.role_id = r.id JOIN permissions p ON p.id = rp.permission_id
            WHERE r.scope = 'team' AND (r.team_id IS NULL OR r.team_id = :teamId)
            ORDER BY 1, 2""")
    List<Object[]> permissionsUsableBy(@Param("teamId") UUID teamId);

    /**
     * The platform roles, then the team roles every team shares: built-in ones first, then by name. Each row: id, name,
     * description, scope, system, locked, and how many users, or for a team role memberships, have it.
     */
    @Query(nativeQuery = true, value = """
            SELECT r.id, r.name, r.description, r.scope, r.is_system, r.is_locked,
                   CASE WHEN r.scope = 'platform' THEN
                       (SELECT count(*) FROM user_roles ur JOIN users u ON u.id = ur.user_id AND u.deleted_at IS NULL
                        WHERE ur.role_id = r.id)
                   ELSE (SELECT count(*) FROM team_member_roles mr
                         JOIN team_members m ON m.id = mr.member_id AND m.status <> 'removed'
                         JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL WHERE mr.role_id = r.id) END
            FROM roles r WHERE r.team_id IS NULL ORDER BY r.scope, r.is_system DESC, lower(r.name), r.id""")
    List<Object[]> shared();

    /** What each of those roles holds: role id and permission. */
    @Query(nativeQuery = true, value = """
            SELECT rp.role_id, p.scope || ':' || p.module || '.' || p.resource || '.' || p.action
            FROM roles r JOIN role_permissions rp ON rp.role_id = r.id JOIN permissions p ON p.id = rp.permission_id
            WHERE r.team_id IS NULL ORDER BY p.scope, p.module, p.resource, p.action""")
    List<Object[]> sharedPermissions();

    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO role_permissions (role_id, role_scope, permission_id, permission_scope)
            SELECT :roleId, :roleScope, p.id, p.scope FROM permissions p
            WHERE p.scope = :scope AND p.module = :module AND p.resource = :resource AND p.action = :action""")
    int grantShared(@Param("roleId") UUID roleId, @Param("roleScope") String roleScope, @Param("scope") String scope,
            @Param("module") String module, @Param("resource") String resource, @Param("action") String action);

    /** Whether a user, a member or an open invitation has the role. */
    @Query(nativeQuery = true, value = """
            SELECT EXISTS (SELECT 1 FROM user_roles ur JOIN users u ON u.id = ur.user_id AND u.deleted_at IS NULL
                           WHERE ur.role_id = :roleId)
                OR EXISTS (SELECT 1 FROM team_member_roles mr
                           JOIN team_members m ON m.id = mr.member_id AND m.status <> 'removed'
                           JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL WHERE mr.role_id = :roleId)
                OR EXISTS (SELECT 1 FROM team_invitations i WHERE i.role_id = :roleId AND i.status = 'pending')""")
    boolean held(@Param("roleId") UUID roleId);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM user_roles WHERE role_id = :roleId")
    void forgetUserHolders(@Param("roleId") UUID roleId);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM team_member_roles WHERE role_id = :roleId")
    void forgetMemberHolders(@Param("roleId") UUID roleId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM roles WHERE id = :roleId AND team_id IS NULL")
    void deleteShared(@Param("roleId") UUID roleId);

    /** Held until the transaction ends, so that changes to who may do what wait for each other. */
    @Query(nativeQuery = true, value = """
            SELECT id FROM roles WHERE is_locked AND scope = 'platform' ORDER BY id FOR UPDATE""")
    List<UUID> lockAccess();

    @Query(nativeQuery = true, value = "SELECT role_id FROM team_member_roles WHERE member_id = :memberId")
    Optional<UUID> roleOfMember(@Param("memberId") UUID memberId);

    @Query(nativeQuery = true, value = """
            SELECT mr.role_id FROM team_members m JOIN team_member_roles mr ON mr.member_id = m.id
            WHERE m.user_id = :userId AND m.team_id = :teamId AND m.status = 'active'""")
    Optional<UUID> roleOfUser(@Param("userId") UUID userId, @Param("teamId") UUID teamId);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM role_permissions WHERE role_id = :roleId")
    void clearPermissions(@Param("roleId") UUID roleId);

    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO role_permissions (role_id, role_scope, permission_id, permission_scope)
            SELECT :roleId, 'team', p.id, p.scope FROM permissions p
            WHERE p.scope = 'team' AND p.module = :module AND p.resource = :resource AND p.action = :action""")
    int grant(@Param("roleId") UUID roleId, @Param("module") String module, @Param("resource") String resource,
            @Param("action") String action);

    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            DELETE FROM team_member_roles mr USING team_members m
            WHERE m.id = mr.member_id AND mr.team_id = :teamId AND mr.role_id = :roleId AND m.status = 'removed'""")
    void forgetRemovedHolders(@Param("teamId") UUID teamId, @Param("roleId") UUID roleId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM roles WHERE id = :roleId AND team_id = :teamId")
    void delete(@Param("teamId") UUID teamId, @Param("roleId") UUID roleId);
}
