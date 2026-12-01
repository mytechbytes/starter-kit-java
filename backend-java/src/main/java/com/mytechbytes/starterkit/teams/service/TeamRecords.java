package com.mytechbytes.starterkit.teams.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.IntSupplier;

import com.mytechbytes.starterkit.common.retention.Prunable;
import com.mytechbytes.starterkit.teams.repository.TeamInvitationRepository;
import org.springframework.stereotype.Component;

/** How long invitations to teams are kept once answered, withdrawn or run out. */
@Component
class TeamRecords implements Prunable {

    private static final Duration KEPT = Duration.ofDays(180);

    private final TeamInvitationRepository invitations;

    TeamRecords(TeamInvitationRepository invitations) {
        this.invitations = invitations;
    }

    @Override
    public Map<String, IntSupplier> expired(Instant now) {
        return Map.of("team invitations", () -> invitations.removeFinished(now.minus(KEPT)));
    }
}
