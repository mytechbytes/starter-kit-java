package com.mytechbytes.starterkit.teams.service;

import java.util.List;

/**
 * What a module opens to a team's programs outside the application. The addresses a key may call are marked where they
 * are, with {@code @OpenToKeys}.
 */
public interface TeamPrograms {

    /** Something recorded about a team that another system can be told of, and what one must see to have it sent. */
    record TeamEvent(String name, String needs) {
    }

    /** In the order screens show them, after the team's own. */
    default List<TeamEvent> events() {
        return List.of();
    }

    /** The details of those records that are passed on. */
    default List<String> details() {
        return List.of();
    }

    /** The permissions of its own that a team's key may be given. */
    default List<String> keyPermissions() {
        return List.of();
    }
}
