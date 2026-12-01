package com.mytechbytes.starterkit.common.access;

import java.util.UUID;

/** Decides what a person may do. The roles module answers it. */
public interface Permissions {

    /** Refuses someone without this permission of the platform's or their own. */
    void require(UUID userId, String permission);

    /**
     * Refuses someone who is not an active member of the team as if there were nothing there, and a member without the
     * permission as forbidden.
     */
    void requireInTeam(UUID userId, UUID teamId, String permission);
}
