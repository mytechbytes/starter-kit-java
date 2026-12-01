package com.mytechbytes.starterkit.rbac.repository;

import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.rbac.entity.UserRole;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface UserRoleRepository extends Repository<UserRole, UUID> {

    Optional<UserRole> findById(UUID userId);

    UserRole save(UserRole role);

    /** Whether a person holds a role nobody may lose and no other account in use holds one. */
    @Query(nativeQuery = true, value = """
            SELECT EXISTS (
                SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                WHERE ur.user_id = :userId AND r.is_locked
            ) AND NOT EXISTS (
                SELECT 1 FROM user_roles ur
                JOIN roles r ON r.id = ur.role_id
                JOIN users u ON u.id = ur.user_id
                WHERE ur.user_id <> :userId AND r.is_locked AND u.status = 'active' AND u.deleted_at IS NULL)""")
    boolean lastLockedHolder(@Param("userId") UUID userId);
}
