package com.mytechbytes.starterkit.rbac.repository;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.rbac.entity.PermissionEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Reads what people may do. The queries name the tables, which other modules look after. */
public interface PermissionRepository extends Repository<PermissionEntity, UUID> {

    List<PermissionEntity> findAll();

    @Query("SELECT p FROM PermissionEntity p ORDER BY p.scope, p.module, p.resource, p.action")
    List<PermissionEntity> catalogue();

    /** What a role holds. */
    @Query(nativeQuery = true, value = """
            SELECT p.* FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id
            WHERE rp.role_id = :roleId""")
    List<PermissionEntity> of(@Param("roleId") UUID roleId);

    /** The permissions a team role may hold. */
    @Query("""
            SELECT p FROM PermissionEntity p WHERE p.scope = 'team' ORDER BY p.module, p.resource, p.action""")
    List<PermissionEntity> teamCatalogue();

    /** What an active account's platform role holds, in the platform and as one's own. */
    @Query(nativeQuery = true, value = """
            SELECT p.* FROM users u
            JOIN user_roles ur ON ur.user_id = u.id
            JOIN role_permissions rp ON rp.role_id = ur.role_id
            JOIN permissions p ON p.id = rp.permission_id
            WHERE u.id = :userId AND u.status = 'active' AND u.deleted_at IS NULL""")
    List<PermissionEntity> platformPermissionsOf(@Param("userId") UUID userId);

    /** Whether an active account is an active member of a team that is not deleted. */
    @Query(nativeQuery = true, value = """
            SELECT EXISTS (
                SELECT 1 FROM team_members m
                JOIN teams t ON t.id = m.team_id
                JOIN users u ON u.id = m.user_id
                WHERE m.team_id = :teamId AND m.user_id = :userId AND m.status = 'active'
                  AND t.deleted_at IS NULL AND u.status = 'active' AND u.deleted_at IS NULL)""")
    boolean isActiveMember(@Param("userId") UUID userId, @Param("teamId") UUID teamId);

    /** The teams in which an active account's active membership holds a permission. */
    @Query(nativeQuery = true, value = """
            SELECT m.team_id FROM team_members m
            JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
            JOIN users u ON u.id = m.user_id AND u.status = 'active' AND u.deleted_at IS NULL
            JOIN team_member_roles mr ON mr.member_id = m.id AND mr.team_id = m.team_id
            JOIN role_permissions rp ON rp.role_id = mr.role_id
            JOIN permissions p ON p.id = rp.permission_id
            WHERE m.user_id = :userId AND m.status = 'active'
              AND p.scope || ':' || p.module || '.' || p.resource || '.' || p.action = :permission""")
    List<UUID> teamsHolding(@Param("userId") UUID userId, @Param("permission") String permission);

    /** The active accounts whose active membership of a team holds a permission. */
    @Query(nativeQuery = true, value = """
            SELECT m.user_id FROM team_members m
            JOIN teams t ON t.id = m.team_id AND t.deleted_at IS NULL
            JOIN users u ON u.id = m.user_id AND u.status = 'active' AND u.deleted_at IS NULL
            JOIN team_member_roles mr ON mr.member_id = m.id AND mr.team_id = m.team_id
            JOIN role_permissions rp ON rp.role_id = mr.role_id
            JOIN permissions p ON p.id = rp.permission_id
            WHERE m.team_id = :teamId AND m.status = 'active'
              AND p.scope || ':' || p.module || '.' || p.resource || '.' || p.action = :permission
            ORDER BY m.user_id""")
    List<UUID> membersHolding(@Param("teamId") UUID teamId, @Param("permission") String permission);

    /** What the person's role in this team holds. */
    @Query(nativeQuery = true, value = """
            SELECT p.* FROM team_members m
            JOIN team_member_roles mr ON mr.member_id = m.id AND mr.team_id = m.team_id
            JOIN role_permissions rp ON rp.role_id = mr.role_id
            JOIN permissions p ON p.id = rp.permission_id
            WHERE m.team_id = :teamId AND m.user_id = :userId AND m.status = 'active'""")
    List<PermissionEntity> teamPermissionsOf(@Param("userId") UUID userId, @Param("teamId") UUID teamId);
}
