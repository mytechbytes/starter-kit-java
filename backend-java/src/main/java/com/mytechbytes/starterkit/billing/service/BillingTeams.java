package com.mytechbytes.starterkit.billing.service;

import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.repository.BillingQueries;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes a team up for a change to its money. Every such change locks the team's row first, so that two of them wait for
 * each other and neither works from figures the other is changing.
 */
@Component
class BillingTeams {

    private final BillingQueries queries;

    BillingTeams(BillingQueries queries) {
        this.queries = queries;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<BillingTeam> hold(UUID teamId) {
        return queries.lockTeam(teamId).map(row -> new BillingTeam(teamId, (String) row[0], (Boolean) row[1],
                (Boolean) row[2], (String) row[3], (String) row[4]));
    }
}
