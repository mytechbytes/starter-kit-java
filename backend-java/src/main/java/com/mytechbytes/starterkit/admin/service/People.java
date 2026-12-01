package com.mytechbytes.starterkit.admin.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.admin.repository.AdminLists;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.service.AccountHelp;
import com.mytechbytes.starterkit.auth.service.Confirmation;
import com.mytechbytes.starterkit.auth.service.PlatformInvitations;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.rbac.dto.RoleDefinition;
import com.mytechbytes.starterkit.rbac.service.RoleAdministration;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.security.service.FactorService;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.teams.service.TeamService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountEdit;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.dto.NewAccount;
import com.mytechbytes.starterkit.users.dto.UserResponse;
import com.mytechbytes.starterkit.users.service.AddressTaken;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What administrators do with people's accounts.
 *
 * <p>One rule runs through all of it: nobody changes the account of someone who can do more than they can, and nobody
 * gives a role that can. It is asked again inside the transaction that makes the change, with changes to access waiting
 * for one another.
 */
@Service
public class People {

    private static final String CREATE = "platform:users.user.create";
    private static final String UPDATE = "platform:users.user.update";
    private static final String DELETE = "platform:users.user.delete";
    private static final String RECOVER = "platform:users.user.recover";
    private static final int MOST_AT_ONCE = 100;

    /** Something done to an account. */
    public enum Action {
        ACTIVATE, SUSPEND, DEACTIVATE, DELETE, INVITE, PASSWORD_RESET, CONFIRMATION, SIGN_OUT
    }

    /** Someone an administrator adds; without a role, they get the installation's for new accounts. */
    public record NewPerson(String name, String email, String roleId) {
    }

    /** An account's form as an administrator sends it: the whole of it. */
    public record Changes(String name, String email, String roleId, String firstName, String lastName, String jobTitle,
            String company) {
    }

    private final UserService users;
    private final RoleService roles;
    private final RoleAdministration definitions;
    private final AccountHelp credentials;
    private final PlatformInvitations invitations;
    private final Confirmation confirmation;
    private final SessionService sessions;
    private final FactorService factors;
    private final TeamService teams;
    private final Notifier notifier;
    private final PlatformSettings settings;
    private final AuditRecorder audit;
    private final AdminLists lists;
    private final TransactionTemplate transaction;
    private final SupportViews views;

    People(UserService users, RoleService roles, RoleAdministration definitions, AccountHelp credentials,
            PlatformInvitations invitations, Confirmation confirmation, SessionService sessions, FactorService factors,
            TeamService teams, Notifier notifier, PlatformSettings settings, AuditRecorder audit, AdminLists lists,
            TransactionTemplate transaction, SupportViews views) {
        this.views = views;
        this.users = users;
        this.roles = roles;
        this.definitions = definitions;
        this.credentials = credentials;
        this.invitations = invitations;
        this.confirmation = confirmation;
        this.sessions = sessions;
        this.factors = factors;
        this.teams = teams;
        this.notifier = notifier;
        this.settings = settings;
        this.audit = audit;
        this.lists = lists;
        this.transaction = transaction;
    }

    private static UUID caller() {
        return Principal.current().orElseThrow(ApiException::unauthorized).userId();
    }

    private static ApiException refused(Message message) {
        return ApiException.of(ErrorCode.FORBIDDEN, message);
    }

    private static ApiException conflict(Message message) {
        return ApiException.of(ErrorCode.CONFLICT, message);
    }

    private static ApiException problem(String field, Message message) {
        return ApiException.invalid(Map.of(field, message), message);
    }

    /** The one acting, as things are inside the transaction. */
    private record Standing(UUID id, Set<String> held) {

        boolean reaches(List<String> permissions) {
            return permissions.stream().allMatch(p -> !p.startsWith("platform:") || held.contains(p));
        }
    }

    /** Asks, inside a transaction, whether the caller may still do this at all. */
    private Standing acting(String needs) {
        var id = caller();
        var standing = new Standing(id, Set.copyOf(roles.platformPermissions(id)));
        if (!standing.held().contains(needs)) {
            throw ApiException.forbidden();
        }
        return standing;
    }

    /** An account about to be changed. last says that nobody else could manage access without it. */
    private record Subject(Account account, boolean last) {
    }

    private record Reach(Standing by, Subject subject) {
    }

    /** The caller and the account they mean to change, refusing one that can do more than they can. */
    private Reach reach(String needs, UUID id) {
        // First, so that two changes to who holds access cannot pass each other.
        var last = roles.isLastAdministrator(id);
        var standing = acting(needs);
        var account = users.find(id).orElseThrow(ApiException::notFound);
        if (!id.equals(standing.id()) && !standing.reaches(roles.heldBy(id))) {
            throw refused(Message.PERSON_MORE_THAN_YOU);
        }
        return new Reach(standing, new Subject(account, last));
    }

    /** Whether the caller may change an account. It only decides what screens offer; each change asks again. */
    private boolean manageable(UUID id) {
        var by = caller();
        return !by.equals(id) && new Standing(by, Set.copyOf(roles.platformPermissions(by))).reaches(roles.heldBy(id));
    }

    /** One account, with how it came to be. */
    public AdminViews.UserDetail detail(UUID id) {
        return transaction.execute(status -> {
            var account = users.find(id).orElseThrow(ApiException::notFound);
            var role = roles.platformRole(id);
            var profile = users.employment(id);
            var row = lists.invitation(id);
            var first = lists.firstSignIn(id);
            var registration = new AdminViews.Registration((String) row[2], NativePage.moment(row[3]),
                    NativePage.moment(row[4]), NativePage.moment(row[5]),
                    first.isEmpty() ? "" : (String) first.getFirst()[0],
                    first.isEmpty() ? null : NativePage.moment(first.getFirst()[1]), NativePage.moment(row[0]),
                    NativePage.moment(row[1]));
            return new AdminViews.UserDetail(
                    UserResponse.of(account, role.map(held -> held.id()).orElse(null),
                            role.map(held -> held.name()).orElse("")),
                    account.firstName(), account.lastName(), profile.company(), account.timezone(), account.language(),
                    profile.country(), manageable(id), views.viewable(id), factors.status(id).enabled(),
                    credentials.connections(id), credentials.consents(id), registration, null);
        });
    }

    private static UUID roleId(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw problem("roleId", Message.CHOOSE_ROLE);
        }
    }

    /** A platform role the caller may give. */
    private RoleDefinition grantable(Standing standing, UUID roleId) {
        var role = definitions.find(roleId).orElseThrow(() -> problem("roleId", Message.CHOOSE_ROLE));
        if (!role.scope().equals("platform")) {
            throw problem("roleId", Message.CHOOSE_PLATFORM_ROLE);
        }
        if (!standing.reaches(role.permissions())) {
            throw problem("roleId", Message.ROLE_BEYOND_YOURS);
        }
        return role;
    }

    /** Makes an account for someone and emails them an invitation to choose their password. */
    public UUID add(NewPerson person) {
        var problems = new LinkedHashMap<String, Message>();
        var name = person.name() == null ? "" : person.name().strip();
        var length = name.codePointCount(0, name.length());
        if (length == 0 || length > 80) {
            problems.put("name", Message.MAX_80_NAME);
        }
        var email = EmailAddresses.normalize(person.email());
        if (email.isEmpty()) {
            problems.put("email", Message.ENTER_VALID_EMAIL);
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalid(problems);
        }
        var chosen = roleId(person.roleId());
        try {
            return transaction.execute(status -> {
                // Holds access still while the role is looked at.
                roles.holdAccess();
                var standing = acting(CREATE);
                var roleId = grantable(standing, chosen != null ? chosen : settings.defaultPlatformRole()).id();
                var space = name.indexOf(' ');
                var first = space < 0 ? name : name.substring(0, space);
                var last = space < 0 ? "" : name.substring(space + 1).strip();
                var account = users.create(new NewAccount(email.get(), false, AccountStatus.INVITED, first, last, name,
                        "", "", "", "", settings.timezone(), settings.language()));
                roles.assignPlatformRole(account.id(), roleId, standing.id());
                invitations.invite(account, standing.id());
                return account.id();
            });
        } catch (AddressTaken e) {
            throw problem("email", Message.ADDRESS_OF_ANOTHER);
        }
    }

    /**
     * Changes someone's details and role. An address given to an account in use takes effect once its person follows the
     * link sent there; the result says whether such a link was sent.
     */
    public boolean update(UUID id, Changes changes) {
        var given = changes.email() == null ? "" : changes.email().strip();
        var email = given.isEmpty() ? "" : EmailAddresses.normalize(given)
                .orElseThrow(() -> problem("email", Message.ENTER_VALID_EMAIL));
        var chosen = roleId(changes.roleId());
        try {
            return transaction.execute(status -> {
                var reach = reach(UPDATE, id);
                var account = reach.subject().account();
                users.edit(id, new AccountEdit(changes.firstName(), changes.lastName(), changes.name(),
                        changes.jobTitle(), changes.company()));
                var now = users.find(id).orElseThrow();
                var held = roles.platformRole(id);
                if (chosen != null && held.filter(role -> role.id().equals(chosen)).isEmpty()) {
                    changeRole(reach, now, held.map(role -> role.name()).orElse(""), chosen);
                }
                var current = account.email() == null ? "" : account.email();
                if (email.equalsIgnoreCase(current)) {
                    return false;
                }
                if (email.isEmpty()) {
                    throw problem("email", Message.ADDRESS_STAYS);
                }
                if (id.equals(reach.by().id())) {
                    throw problem("email", Message.OWN_ADDRESS_UNDER_SECURITY);
                }
                var invited = account.status() == AccountStatus.INVITED;
                if (!invited && account.status() != AccountStatus.ACTIVE) {
                    throw ApiException.field("email", Message.ADDRESS_FIXED_WHILE,
                            Map.of("status", account.status().stored()));
                }
                var other = users.findByEmail(email).filter(found -> !found.id().equals(id));
                if (other.filter(found -> found.status() != AccountStatus.PENDING || invited).isPresent()) {
                    throw problem("email", Message.ADDRESS_OF_ANOTHER);
                }
                if (invited) {
                    // Nothing signs in to it yet, so the address is simply corrected, and invited there instead.
                    users.setInvitedEmail(id, email);
                    invitations.invite(users.find(id).orElseThrow(), reach.by().id());
                    return false;
                }
                credentials.proposeEmail(now, email);
                return true;
            });
        } catch (AddressTaken e) {
            throw problem("email", Message.ADDRESS_OF_ANOTHER);
        }
    }

    private void changeRole(Reach reach, Account account, String from, UUID chosen) {
        if (account.id().equals(reach.by().id())) {
            throw problem("roleId", Message.OWN_ROLE_STAYS);
        }
        var next = grantable(reach.by(), chosen);
        if (reach.subject().last() && !next.locked()) {
            throw conflict(Message.ONLY_ADMINISTRATOR);
        }
        roles.assignPlatformRole(account.id(), next.id(), reach.by().id());
        record("user.role_changed", account.id(), Map.of("from", from, "to", next.name()));
        if (account.status() == AccountStatus.ACTIVE) {
            tell(account.id(), Event.PLATFORM_ROLE_CHANGED, Map.of("Role", next.name()));
        }
    }

    /** Carries out an action on one account. */
    public void act(Action action, UUID id) {
        transaction.executeWithoutResult(status -> apply(action, id));
    }

    /** Carries out an action on several accounts: on all of them, or none. */
    public int actOnAll(Action action, List<UUID> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > MOST_AT_ONCE) {
            throw problem("ids", Message.CHOOSE_ACCOUNTS);
        }
        transaction.executeWithoutResult(status -> {
            for (var id : ids) {
                try {
                    apply(action, id);
                } catch (ApiException refusal) {
                    // Which one stopped the rest.
                    var named = ids.size() == 1 ? null : users.find(id).orElse(null);
                    throw named == null ? refusal : refusal.about(named.displayName());
                }
            }
        });
        return ids.size();
    }

    private void apply(Action action, UUID id) {
        var reach = reach(action == Action.DELETE ? DELETE : UPDATE, id);
        var account = reach.subject().account();
        if (id.equals(reach.by().id())) {
            throw refused(Message.NOT_YOUR_OWN_ACCOUNT);
        }
        // Nobody shuts out the only person who can manage access.
        Consumer<Subject> leaving = subject -> {
            if (subject.last()) {
                throw conflict(Message.ONLY_ADMINISTRATOR);
            }
        };
        switch (action) {
            case ACTIVATE -> {
                if (!users.setStatus(id, AccountStatus.ACTIVE, AccountStatus.SUSPENDED, AccountStatus.DEACTIVATED)) {
                    throw conflict(Message.ONLY_SUSPENDED_ACTIVATE);
                }
                tell(id, Event.ACCOUNT_ENABLED, Map.of());
            }
            case SUSPEND -> {
                leaving.accept(reach.subject());
                shut(id, users.setStatus(id, AccountStatus.SUSPENDED, AccountStatus.ACTIVE),
                        Message.ONLY_ACTIVE_SUSPEND, Message.WAS_SUSPENDED);
            }
            case DEACTIVATE -> {
                leaving.accept(reach.subject());
                shut(id, users.setStatus(id, AccountStatus.DEACTIVATED, AccountStatus.ACTIVE, AccountStatus.SUSPENDED),
                        Message.ONLY_ACTIVE_DEACTIVATE, Message.WAS_DEACTIVATED);
            }
            case DELETE -> {
                leaving.accept(reach.subject());
                var owned = teams.ownedWithOthers(id);
                if (!owned.isEmpty()) {
                    throw ApiException.of(ErrorCode.CONFLICT, Message.THEY_OWN_TEAMS,
                            Map.of("value1", String.join(", ", owned)));
                }
                teams.leaveAll(id);
                credentials.close(id);
                users.softDelete(id);
            }
            case INVITE -> invitations.invite(account, reach.by().id());
            case PASSWORD_RESET -> credentials.sendPasswordReset(account);
            case CONFIRMATION -> credentials.sendConfirmation(account);
            case SIGN_OUT -> {
                record("user.signed_out", id, Map.of());
                sessions.endAll(id, SessionService.ENDED_BY_ADMINISTRATOR);
            }
        }
    }

    private void shut(UUID id, boolean moved, Message cannot, Message change) {
        if (!moved) {
            throw conflict(cannot);
        }
        credentials.endLinks(id);
        sessions.endAll(id, SessionService.ENDED_BY_ADMINISTRATOR);
        tell(id, Event.ACCOUNT_DISABLED, Map.of("Change", change.english()));
    }

    /**
     * Runs a change to how someone else signs in. The caller shows again who they are, so that a session left open or
     * taken over is not enough to take another account.
     */
    private void helpSignIn(UUID id, String currentPassword, Consumer<Account> change) {
        if (caller().equals(id)) {
            throw refused(Message.NOT_YOUR_OWN_ACCOUNT);
        }
        // Before the transaction: checking a password is slow on purpose, and nothing should wait for it.
        confirmation.require(currentPassword);
        transaction.executeWithoutResult(status -> change.accept(reach(RECOVER, id).subject().account()));
    }

    /**
     * Switches off two-step verification for someone who has lost both their app and their recovery codes. It signs
     * them out everywhere and tells them.
     */
    public void turnOffSecondStep(UUID id, String currentPassword) {
        helpSignIn(id, currentPassword, account -> {
            if (!factors.status(id).enabled()) {
                throw conflict(Message.SECOND_STEP_NOT_ON);
            }
            factors.disable(id);
            sessions.endAll(id, SessionService.ENDED_BY_ADMINISTRATOR);
            record("user.two_step_turned_off", id, Map.of());
            tell(id, Event.SECOND_STEP_REMOVED, Map.of());
        });
    }

    /**
     * Starts moving the account of someone who cannot sign in to an address they can read. Nothing changes until the
     * link sent there is followed and a new password chosen. The old address is told, and signing in there cancels it.
     */
    public void recover(UUID id, String address, String currentPassword) {
        var email = EmailAddresses.normalize(address).orElseThrow(() -> problem("email", Message.ENTER_VALID_EMAIL));
        helpSignIn(id, currentPassword, account -> {
            if (account.status() != AccountStatus.ACTIVE) {
                throw conflict(Message.ONLY_ACTIVE_RECOVERED);
            }
            if (account.email() != null && account.email().equalsIgnoreCase(email)) {
                throw problem("email", Message.THEIR_ADDRESS_ALREADY);
            }
            if (users.findByEmail(email).filter(found -> !found.id().equals(id)
                    && found.status() != AccountStatus.PENDING).isPresent()) {
                throw problem("email", Message.ADDRESS_OF_ANOTHER);
            }
            record("user.recovery_started", id, Map.of());
            credentials.startRecovery(account, email);
        });
    }

    /** Tells an account's person about a change an administrator made. */
    private void tell(UUID userId, Event event, Map<String, String> data) {
        notifier.notify(event, userId, data, "/settings/security");
    }

    private void record(String action, UUID id, Map<String, Object> metadata) {
        audit.record(new AuditEntry(AuditEntry.Category.ADMIN, action, "user", id, null, metadata));
    }
}
