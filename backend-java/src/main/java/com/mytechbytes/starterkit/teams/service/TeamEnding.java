package com.mytechbytes.starterkit.teams.service;

import java.util.UUID;

/** Told, in the same change, that a team has been archived or deleted. */
public interface TeamEnding {

    void ended(UUID teamId);
}
