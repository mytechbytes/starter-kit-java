package com.mytechbytes.starterkit.rbac.service;

import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.rbac.entity.PermissionEntity;
import com.mytechbytes.starterkit.rbac.repository.PermissionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides what a person may do, from the database each time it is asked, so that a change of role counts at once. Asked
 * by every guarded address, and again by a service inside the change it makes.
 */
@Service
public class Authorizer implements Permissions {

    private final PermissionRepository permissions;

    Authorizer(PermissionRepository permissions) {
        this.permissions = permissions;
    }

    @Override
    @Transactional(readOnly = true)
    public void require(UUID userId, String permission) {
        // A team's permission is never granted this way, whatever a platform role may be made to hold.
        // A key is for one team: it holds nothing of the platform's or its maker's own.
        if (permission.startsWith("team:") || Keys.of(userId).isPresent()
                || permissions.platformPermissionsOf(userId).stream().map(PermissionEntity::name).noneMatch(permission::equals)) {
            throw ApiException.forbidden();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void requireInTeam(UUID userId, UUID teamId, String permission) {
        var key = Keys.of(userId);
        // To a key, every other team is as unknown as to a stranger.
        if (key.filter(k -> !k.teamId().equals(teamId)).isPresent() || !permissions.isActiveMember(userId, teamId)) {
            throw ApiException.notFound();
        }
        if (key.filter(k -> !k.permissions().contains(permission)).isPresent()) {
            throw ApiException.forbidden();
        }
        if (permissions.teamPermissionsOf(userId, teamId).stream().map(PermissionEntity::name).noneMatch(permission::equals)) {
            throw ApiException.forbidden();
        }
    }
}
