package com.mytechbytes.starterkit.integrations.webhooks.service;

import org.springframework.stereotype.Component;
import java.util.stream.Stream;
import java.util.LinkedHashMap;
import com.mytechbytes.starterkit.teams.service.TeamPrograms.TeamEvent;
import com.mytechbytes.starterkit.teams.service.TeamPrograms;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** What can be sent to a webhook: what happens in a team, and what modules say of their own. */
@Component
class WebhookEvents {

    /** Sent when someone tries a webhook out. It needs no choosing. */
    static final String PING = "webhook.ping";

    private static final String TEAM = "team:teams.team.read";
    private static final String MEMBERS = "team:members.member.read";

    /** A team's own, in the order screens show them. Adding one here is all it takes for it to be offered. */
    private static final List<TeamEvent> TEAM_EVENTS = List.of(new TeamEvent("team.updated", TEAM),
            new TeamEvent("team.archived", TEAM), new TeamEvent("team.restored", TEAM),
            new TeamEvent("team.ownership_transferred", MEMBERS), new TeamEvent("team.member_added", MEMBERS),
            new TeamEvent("team.member_role_changed", MEMBERS), new TeamEvent("team.member_suspended", MEMBERS),
            new TeamEvent("team.member_reactivated", MEMBERS), new TeamEvent("team.member_removed", MEMBERS),
            new TeamEvent("team.member_left", MEMBERS), new TeamEvent("team.member_invited", MEMBERS),
            new TeamEvent("team.invitation_accepted", MEMBERS), new TeamEvent("team.invitation_rejected", MEMBERS),
            new TeamEvent("team.invitation_cancelled", MEMBERS));

    /**
     * The details of a team's records that are passed on. Nothing else is: a record may hold names, reasons and other
     * things people wrote, which a receiver can ask the API for if it may.
     */
    private static final List<String> TEAM_DETAILS = List.of("roleId", "from", "byAdministrator");

    private final List<TeamEvent> all;
    private final List<String> told;

    WebhookEvents(List<TeamPrograms> modules) {
        this.all = Stream.concat(TEAM_EVENTS.stream(), modules.stream().flatMap(m -> m.events().stream())).toList();
        this.told = Stream.concat(TEAM_DETAILS.stream(), modules.stream().flatMap(m -> m.details().stream()))
                .distinct().toList();
    }

    List<TeamEvent> all() {
        return all;
    }

    Optional<TeamEvent> named(String name) {
        return all.stream().filter(event -> event.name().equals(name)).findFirst();
    }

    Map<String, Object> passedOn(Map<String, Object> metadata) {
        var out = new LinkedHashMap<String, Object>();
        told.forEach(name -> {
            if (metadata.containsKey(name)) {
                out.put(name, metadata.get(name));
            }
        });
        return out;
    }
}
