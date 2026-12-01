package com.mytechbytes.starterkit.admin.service;

import java.util.Map;
import java.util.Optional;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.service.PlatformInvitations;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.dto.NewAccount;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The first administrator, and the way back in when nobody who can do everything can sign in. Only someone who can run
 * the program on the server reaches this: no address does, and nothing here asks who is acting.
 */
@Service
public class Appoint {

    /** The built-in role that holds everything. It says which role to give, never what anyone may do. */
    private static final String FULL_ACCESS = "super_admin";

    /** What was done: an invitation was sent, or an account in use was given the role. */
    public enum Done { INVITED, PROMOTED }

    /** Why nothing was done, said to whoever ran the command. */
    public static final class Refused extends RuntimeException {
        Refused(String message) {
            super(message);
        }
    }

    private final UserService users;
    private final RoleService roles;
    private final PlatformSettings platform;
    private final PlatformInvitations invitations;
    private final Notifier notifier;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;

    Appoint(UserService users, RoleService roles, PlatformSettings platform, PlatformInvitations invitations,
            Notifier notifier, AuditRecorder audit, TransactionTemplate transaction) {
        this.users = users;
        this.roles = roles;
        this.platform = platform;
        this.invitations = invitations;
        this.notifier = notifier;
        this.audit = audit;
        this.transaction = transaction;
    }

    /**
     * Makes the person at an address an administrator with every permission. An account is given the role only if its
     * address has been shown to be its owner's: where confirming addresses is switched off, someone could otherwise
     * register another's address beforehand and be handed the platform. A name is needed for a new account.
     */
    public Done administrator(String email, String name) {
        var address = EmailAddresses.normalize(email)
                .orElseThrow(() -> new Refused("that is not an email address"));
        var given = name == null ? "" : name.strip();
        return transaction.execute(status -> {
            // Holds access still while it changes.
            roles.holdAccess();
            var role = roles.byKey(FULL_ACCESS)
                    .orElseThrow(() -> new IllegalStateException("there is no role " + FULL_ACCESS));
            Optional<Account> existing = users.findByEmail(address);
            // A registration nobody confirmed has no owner: it gives way.
            if (existing.filter(a -> a.status() == AccountStatus.PENDING).isPresent()) {
                users.discardPending(existing.get().id());
                existing = Optional.empty();
            }
            Account account;
            var done = Done.INVITED;
            if (existing.isEmpty()) {
                var length = given.codePointCount(0, given.length());
                if (length == 0 || length > 80) {
                    throw new Refused("there is no account at this address: give the person's name as well, "
                            + "of at most 80 characters");
                }
                var space = given.indexOf(' ');
                account = users.create(new NewAccount(address, false, AccountStatus.INVITED,
                        space < 0 ? given : given.substring(0, space),
                        space < 0 ? "" : given.substring(space + 1).strip(), given, "", "", "", "",
                        platform.timezone(), platform.language()));
            } else {
                account = existing.get();
                if (account.status() == AccountStatus.ACTIVE) {
                    if (account.emailVerifiedAt() == null) {
                        throw new Refused("this account's address has never been confirmed, so it may not be its "
                                + "owner's: confirm it first");
                    }
                    done = Done.PROMOTED;
                } else if (account.status() != AccountStatus.INVITED) {
                    throw new Refused("this account is " + account.status().stored()
                            + ": it is not given the role as it is");
                }
            }
            roles.assignPlatformRole(account.id(), role.id(), null);
            audit.record(new AuditEntry(AuditEntry.Category.ADMIN, "user.made_administrator", "user", account.id(),
                    null, Map.of("by", "server command")));
            if (done == Done.INVITED) {
                invitations.invite(account, null);
            } else {
                notifier.notify(Event.PLATFORM_ROLE_CHANGED, account.id(), Map.of("Role", role.name()), "/dashboard");
            }
            return done;
        });
    }
}
