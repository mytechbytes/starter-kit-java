package com.mytechbytes.starterkit.rbac.service;

import java.util.Set;
import java.util.UUID;

/** What the installation's settings say about roles. The administration module answers it. */
public interface RoleSettings {

    /** The roles the settings give to people, which therefore cannot be deleted. */
    Set<UUID> referencedRoles();

    /** The role everyone who joins gets. */
    UUID defaultPlatformRole();
}
