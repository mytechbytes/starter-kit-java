package com.mytechbytes.starterkit.admin.service;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import com.mytechbytes.starterkit.admin.repository.AdminLists;
import com.mytechbytes.starterkit.auth.service.AccountHelp;
import com.mytechbytes.starterkit.auth.service.Confirmation;
import com.mytechbytes.starterkit.auth.service.PlatformInvitations;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.service.TeamService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.AddressTaken;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Accounts and teams that were deleted: bringing an account back, or erasing what says whose it was. */
@Service
public class Removed {

    private static final String DELETE = "platform:users.user.delete";

    private final AdminLists lists;
    private final UserService users;
    private final RoleService roles;
    private final PlatformSettings settings;
    private final AccountHelp credentials;
    private final PlatformInvitations invitations;
    private final Confirmation confirmation;
    private final TeamService teams;
    private final TransactionTemplate transaction;

    Removed(AdminLists lists, UserService users, RoleService roles, PlatformSettings settings,
            AccountHelp credentials, PlatformInvitations invitations, Confirmation confirmation, TeamService teams,
            TransactionTemplate transaction) {
        this.lists = lists;
        this.users = users;
        this.roles = roles;
        this.settings = settings;
        this.credentials = credentials;
        this.invitations = invitations;
        this.confirmation = confirmation;
        this.teams = teams;
        this.transaction = transaction;
    }

    @Transactional(readOnly = true)
    public ListPage<AdminViews.DeletedAccount> accounts(String search, ListQuery query) {
        var found = lists.deletedAccounts(search, query);
        return ListPage.of(found.rows().stream().map(row -> new AdminViews.DeletedAccount((java.util.UUID) row[0],
                (String) row[1], (String) row[2], (String) row[3], (String) row[4], NativePage.moment(row[6]),
                // A registration that was never confirmed has nothing to bring back.
                !"pending".equals(row[5]))).toList(), found.total(), query);
    }

    @Transactional(readOnly = true)
    public ListPage<AdminViews.DeletedTeam> teams(String search, ListQuery query) {
        var found = lists.deletedTeams(search, query);
        return ListPage.of(found.rows().stream().map(row -> new AdminViews.DeletedTeam((java.util.UUID) row[0],
                (String) row[1], (String) row[2], ((Number) row[3]).longValue(), NativePage.moment(row[4]),
                (Boolean) row[5])).toList(), found.total(), query);
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    /**
     * Runs a change to a deleted account, with the same reach as over any account: nobody acts on one that could do
     * more than they can.
     */
    private void change(UUID id, BiConsumer<UUID, Account> work) {
        var by = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        transaction.executeWithoutResult(status -> {
            roles.holdAccess();
            var held = Set.copyOf(roles.platformPermissions(by));
            if (!held.contains(DELETE)) {
                throw ApiException.forbidden();
            }
            var account = users.lockDeleted(id).orElseThrow(ApiException::notFound);
            if (!roles.heldBy(id).stream().allMatch(p -> !p.startsWith("platform:") || held.contains(p))) {
                throw ApiException.of(ErrorCode.FORBIDDEN, Message.PERSON_MORE_THAN_YOU);
            }
            work.accept(by, account);
        });
    }

    /**
     * Brings a deleted account back. Its teams are not brought back with it, and its password went when it was deleted:
     * someone with an address is invited to choose a new one. A suspended or deactivated account stays so.
     */
    public void restore(UUID id) {
        try {
            change(id, (by, account) -> {
                if (account.status() == AccountStatus.PENDING) {
                    throw conflict(Message.NOTHING_TO_BRING_BACK);
                }
                var status = account.status() == AccountStatus.ACTIVE && account.email() != null
                        ? AccountStatus.INVITED : account.status();
                // A role that was deleted since is replaced by the one everyone who joins gets.
                if (roles.platformRole(id).isEmpty()) {
                    roles.assignPlatformRole(id, settings.defaultPlatformRole(), by);
                }
                users.restore(id, status);
                var back = users.find(id).orElseThrow();
                // One waiting to be taken up is sent a new invitation; any other gets a team of its own again.
                if (back.status() == AccountStatus.INVITED) {
                    invitations.invite(back, by);
                } else if (settings.createPersonalTeam()
                        && teams.membershipsOf(id).stream().noneMatch(m -> m.personal())) {
                    teams.createPersonal(back.displayName(), id);
                }
            });
        } catch (AddressTaken e) {
            throw conflict(e.phone() ? Message.NUMBER_NOW_USED : Message.ADDRESS_TAKEN_SINCE);
        }
    }

    /**
     * Removes for good what says whose a deleted account was. It cannot be undone, so the caller shows again who they
     * are.
     */
    public void erase(UUID id, String currentPassword) {
        confirmation.require(currentPassword);
        change(id, (by, account) -> {
            credentials.forget(account);
            users.eraseDeleted(id);
        });
    }
}
