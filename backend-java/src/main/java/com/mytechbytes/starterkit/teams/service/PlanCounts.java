package com.mytechbytes.starterkit.teams.service;

import java.util.UUID;

/**
 * How many a team has of one thing a plan can limit, said by whoever keeps it. A limit nobody counts, because its module
 * is not part of the program, is one of which every team has none.
 */
public interface PlanCounts {

    /** The limit's name, such as "apiKeys". */
    String limit();

    long of(UUID teamId);
}
