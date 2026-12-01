package com.mytechbytes.starterkit.teams.dto;

import java.util.UUID;

import com.mytechbytes.starterkit.common.list.ListQuery;

/** Which lines of a team's lists: those matching the words, of a status and a role, in an order. */
public record PeopleQuery(String search, String status, UUID roleId, ListQuery page) {
}
