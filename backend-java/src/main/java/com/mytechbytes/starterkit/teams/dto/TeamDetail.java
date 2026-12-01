package com.mytechbytes.starterkit.teams.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One team with the caller's place in it: their permissions there now, and what a new invitation starts with.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record TeamDetail(UUID id, String name, String slug, String description, String logoUrl, boolean isPersonal,
        boolean isOwner, String ownerName, UUID roleId, String roleName, long memberCount, Instant archivedAt,
        Instant joinedAt, Instant createdAt, UUID memberId, List<String> permissions, UUID defaultRoleId,
        int invitationDays) {

    public static TeamDetail of(TeamResponse team, UUID memberId, List<String> permissions, UUID defaultRoleId,
            int invitationDays) {
        return new TeamDetail(team.id(), team.name(), team.slug(), team.description(), team.logoUrl(),
                team.isPersonal(), team.isOwner(), team.ownerName(), team.roleId(), team.roleName(),
                team.memberCount(), team.archivedAt(), team.joinedAt(), team.createdAt(), memberId, permissions,
                defaultRoleId, invitationDays);
    }
}
