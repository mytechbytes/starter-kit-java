package com.mytechbytes.starterkit.admin.service;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.admin.repository.AdminLists;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.notifications.service.Catalogue;
import com.mytechbytes.starterkit.users.dto.UserResponse;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The lists administrators look at. It checks no permission: the addresses that reach it do. */
@Service
@Transactional(readOnly = true)
public class Directory {

    private final AdminLists lists;
    private final Catalogue messages;
    private final UserService users;
    private final Permissions permissions;

    Directory(AdminLists lists, Catalogue messages, UserService users, Permissions permissions) {
        this.users = users;
        this.permissions = permissions;
        this.lists = lists;
        this.messages = messages;
    }

    static UserResponse person(Object[] row) {
        var email = (String) row[1];
        return new UserResponse((UUID) row[0], (String) row[7], email, email != null && row[2] != null,
                (String) row[3], (UUID) row[10], (String) row[11], (String) row[4], (String) row[8],
                row[9] == null ? null : "/api/v1/files/" + row[9], NativePage.moment(row[5]),
                NativePage.moment(row[6]));
    }

    public ListPage<UserResponse> people(String search, String status, UUID roleId, ListQuery query) {
        var found = lists.people(search, status, roleId, query);
        return ListPage.of(found.rows().stream().map(Directory::person).toList(), found.total(), query);
    }

    /** Refuses an address that names no account. */
    public void existing(UUID userId) {
        users.find(userId).orElseThrow(ApiException::notFound);
    }

    /** Refuses a caller who may not see people, for an address that shows more than its own rule covers. */
    public void requireUserReader() {
        permissions.require(Principal.current().orElseThrow(ApiException::unauthorized).userId(),
                "platform:users.user.read");
    }

    public List<AdminViews.UserTeam> teamsOf(UUID userId) {
        existing(userId);
        return lists.memberships(userId).stream().map(row -> new AdminViews.UserTeam((UUID) row[0], (UUID) row[1],
                (String) row[2], (String) row[3], (String) row[4], (Boolean) row[5], (Boolean) row[6],
                NativePage.moment(row[7]), NativePage.moment(row[8]))).toList();
    }

    private static AdminViews.Team team(Object[] row) {
        return new AdminViews.Team((UUID) row[0], (String) row[1], (String) row[2], (UUID) row[3], (String) row[4],
                (String) row[5], ((Number) row[6]).longValue(), (Boolean) row[7], (String) row[8],
                NativePage.moment(row[9]), NativePage.moment(row[10]));
    }

    public ListPage<AdminViews.Team> teams(String search, String status, ListQuery query) {
        var found = lists.teams(null, search, status, query);
        return ListPage.of(found.rows().stream().map(Directory::team).toList(), found.total(), query);
    }

    public AdminViews.Team team(UUID teamId) {
        var found = lists.teams(teamId, "", null, new ListQuery(1, 1, "name", false));
        if (found.rows().isEmpty()) {
            throw ApiException.notFound();
        }
        return team(found.rows().getFirst());
    }

    /** Those who have a role, or are in a team. */
    public ListPage<AdminViews.Holder> holders(boolean team, UUID roleId, UUID teamId, String search, ListQuery query) {
        var found = lists.holders(team, roleId, teamId, search, query);
        return ListPage.of(found.rows().stream().map(row -> new AdminViews.Holder((UUID) row[1], (String) row[2],
                (String) row[3], (String) row[4], (UUID) row[5], (String) row[6], (UUID) row[7])).toList(),
                found.total(), query);
    }

    public ListPage<AdminViews.Delivery> deliveries(String search, String status, String channel, ListQuery query) {
        var found = lists.deliveries(search, status, channel, query);
        return ListPage.of(found.rows().stream().map(row -> {
            var event = (String) row[4];
            var name = messages.find(event).map(definition -> definition.name()).orElse(event);
            return new AdminViews.Delivery((UUID) row[0], NativePage.moment(row[1]), (String) row[2],
                    (String) row[3], event, name, (UUID) row[6], (String) row[5], (String) row[7],
                    ((Number) row[8]).intValue(), (String) row[9], NativePage.moment(row[10]));
        }).toList(), found.total(), query);
    }
}
