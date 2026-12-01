package com.mytechbytes.starterkit.rbac.service;

import java.util.UUID;

/** How many roles of its own a team's plan allows. */
public interface TeamRoleLimit {

    /** Refuses one more role to a team that has {@code have} and may have no more. */
    void room(UUID teamId, long have);
}
