package com.mytechbytes.starterkit.rbac.service;

import java.util.UUID;

/** What changing roles needs of teams, which another module looks after. */
public interface TeamHolder {

    /** Keeps the team's members and invitations from changing until the transaction ends. */
    void hold(UUID teamId);

    /** Whether a member or an open invitation has the role. */
    boolean roleInUse(UUID teamId, UUID roleId);

    /** Tells those who hold a role that what it may do was edited, except whoever edited it. */
    void permissionsChanged(UUID teamId, UUID roleId, String roleName);
}
