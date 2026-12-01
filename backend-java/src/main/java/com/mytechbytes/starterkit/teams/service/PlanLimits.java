package com.mytechbytes.starterkit.teams.service;

import java.util.UUID;

/** How many of something a team may have. A module that keeps plans takes the place of the one without limits. */
public interface PlanLimits {

    /** Refuses one more of something to a team that has {@code have} of it and may have no more. */
    void room(UUID teamId, String what, long have);

    /** Refuses files that would bring a team's to more than {@code bytes} allows. */
    default void storageRoom(UUID teamId, long bytes) {
    }

    /** Counts a request made with one of a team's API keys, and refuses it where the plan has none left. */
    default void countRequest(UUID teamId) {
    }
}
