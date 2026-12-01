package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.dto.Overview;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.auth.repository.PasswordResetRepository;
import com.mytechbytes.starterkit.common.crypto.PasswordHasher;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.security.service.FactorException;
import com.mytechbytes.starterkit.security.service.FactorService;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.teams.service.TeamService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.AddressTaken;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a signed-in person does to their own account: the credentials, the addresses they sign in with, and leaving.
 * Each concerns the caller's own account only.
 */
@Service
public class AccountService {

    private final Reauth reauth;
    private final UserService users;
    private final Passwords passwords;
    private final PasswordResetRepository resets;
    private final EmailLinkRepository links;
    private final EmailLinks emailLinks;
    private final PhoneService phones;
    private final Identities identities;
    private final ProviderService providers;
    private final WaysIn ways;
    private final FactorService factors;
    private final SessionService sessions;
    private final RoleService roles;
    private final TeamService teams;
    private final PlatformSettings platform;
    private final AuthLimits limits;
    private final Outbound outbound;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final AccountHelp help;

    AccountService(Reauth reauth, UserService users, Passwords passwords, PasswordResetRepository resets,
            EmailLinkRepository links, EmailLinks emailLinks, PhoneService phones, Identities identities, ProviderService providers,
            WaysIn ways, FactorService factors, SessionService sessions, RoleService roles,
            TeamService teams, PlatformSettings platform, AuthLimits limits, Outbound outbound,
            AuditRecorder audit, TransactionTemplate transaction, Clock clock, AccountHelp help) {
        this.help = help;
        this.reauth = reauth;
        this.users = users;
        this.passwords = passwords;
        this.resets = resets;
        this.links = links;
        this.emailLinks = emailLinks;
        this.phones = phones;
        this.identities = identities;
        this.providers = providers;
        this.ways = ways;
        this.factors = factors;
        this.sessions = sessions;
        this.roles = roles;
        this.teams = teams;
        this.platform = platform;
        this.limits = limits;
        this.outbound = outbound;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    private void record(String action, UUID userId) {
        audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, action, "user", userId));
    }

    /** Sets a new password, or a first one, and signs the other devices out. */
    public void changePassword(String currentPassword, String newPassword) {
        if (!PasswordHasher.acceptable(newPassword)) {
            throw ApiException.invalid(Map.of("newPassword", Message.PASSWORD_LENGTH), Message.PASSWORD_LENGTH);
        }
        var caller = reauth.own();
        var account = caller.account();
        // A password signs in together with an address, which must be known to be the person's.
        if (!passwords.has(account.id()) && (account.email() == null || account.emailVerifiedAt() == null)) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.ADD_EMAIL_FIRST);
        }
        reauth.confirm(caller, currentPassword);
        var hash = passwords.hash(newPassword);
        transaction.executeWithoutResult(status -> {
            passwords.store(account.id(), hash);
            resets.endAll(account.id(), clock.instant());
            sessions.endOthers(account.id(), caller.principal().sessionId(), SessionService.CREDENTIALS_CHANGED);
            record("password.changed", account.id());
            outbound.tellAt(account, Event.PASSWORD_CHANGED, Map.of("Devices", "your other devices were"));
        });
    }

    /**
     * Sends a link to a new address. The account keeps the old one until the link is followed. If the new address
     * belongs to another account its owner is told instead, and the answer is the same.
     */
    public void requestEmailChange(String newEmail, String currentPassword) {
        var email = EmailAddresses.normalize(newEmail).orElseThrow(() -> ApiException.invalid(
                Map.of("email", Message.ENTER_VALID_EMAIL), Message.ENTER_VALID_EMAIL));
        var caller = reauth.own();
        var account = caller.account();
        if (account.email() != null && account.email().equalsIgnoreCase(email) && account.emailVerifiedAt() != null) {
            throw ApiException.invalid(Map.of("email", Message.ADDRESS_IS_YOURS), Message.ADDRESS_IS_YOURS);
        }
        reauth.confirm(caller, currentPassword);
        sendChange(account, email);
    }

    private void sendChange(Account account, String email) {
        limits.hit(AuthLimits.EMAIL_CHANGES, account.id().toString());
        limits.hit(AuthLimits.MAIL_TO_ADDRESS, limits.subject("change", email.toLowerCase(Locale.ROOT)));
        transaction.executeWithoutResult(status -> {
            var other = users.findByEmail(email)
                    .filter(found -> !found.id().equals(account.id()) && found.status() != AccountStatus.PENDING);
            if (other.isPresent()) {
                // A link nobody receives, so that this account shows the same waiting change.
                emailLinks.unsent(account.id(), email);
                emailLinks.sendAccountExists(other.get());
            } else {
                emailLinks.send(account, email, EmailLinks.CHANGE);
            }
            record("email.change_requested", account.id());
        });
    }

    /** Sends the link that is waiting once more: that of a change, or the confirmation of the address in use. */
    public void resendEmailLink() {
        var account = reauth.own().account();
        var waiting = links.waiting(account.id(), EmailLinks.CHANGE, clock.instant());
        if (!waiting.isEmpty()) {
            sendChange(account, waiting.getFirst().email());
            return;
        }
        if (account.email() == null || account.emailVerifiedAt() != null) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.NOTHING_TO_CONFIRM);
        }
        limits.hit(AuthLimits.MAIL_TO_ADDRESS,
                limits.subject("registration", account.email().toLowerCase(Locale.ROOT)));
        transaction.executeWithoutResult(
                status -> emailLinks.send(account, account.email(), EmailLinks.ADDRESS));
    }

    /** Stops a change that is waiting. */
    public void cancelEmailChange() {
        var account = reauth.own().account();
        transaction.executeWithoutResult(
                status -> links.end(account.id(), EmailLinks.CHANGE, clock.instant()));
    }

    /** Sends a code to a new mobile number, and says the number as it will be kept. */
    public String requestPhoneChange(String number, String country, String currentPassword) {
        var phone = phones.parse(number, country);
        var caller = reauth.own();
        var account = caller.account();
        if (phone.equals(account.phone())) {
            throw ApiException.invalid(Map.of("phone", Message.NUMBER_IS_YOURS), Message.NUMBER_IS_YOURS);
        }
        reauth.confirm(caller, currentPassword);
        limits.hit(AuthLimits.PHONE_CHANGES, account.id().toString());
        phones.sendChangeCode(account, phone);
        return phone;
    }

    /** Gives the account the number whose code is right. */
    public void confirmPhoneChange(String number, String code) {
        var phone = phones.parse(number, "");
        var account = reauth.own().account();
        phones.checkChangeCode(account, phone, code);
        try {
            transaction.executeWithoutResult(status -> {
                users.setPhone(account.id(), phone);
                outbound.tellAt(account, Event.PHONE_CHANGED, Map.of("Number", phone));
            });
        } catch (AddressTaken e) {
            // Said only to someone who received the code, so to whoever holds the number.
            throw ApiException.of(ErrorCode.CONFLICT, Message.NUMBER_USED);
        }
    }

    /** Takes the mobile number off the account. */
    public void removePhone(String currentPassword) {
        var account = reauth.proven(currentPassword).account();
        if (account.phone() == null) {
            return;
        }
        ways.keepOne(account, WaysIn.PHONE);
        transaction.executeWithoutResult(status -> {
            users.removePhone(account.id());
            outbound.tellAt(account, Event.PHONE_REMOVED, Map.of());
        });
    }

    /** Removes a provider from the account. */
    public void disconnect(String provider, String currentPassword) {
        var account = reauth.proven(currentPassword).account();
        if (identities.list(account.id()).stream().noneMatch(c -> c.provider().equals(provider))) {
            throw ApiException.notFound();
        }
        ways.keepOne(account, provider);
        transaction.executeWithoutResult(status -> {
            if (!identities.remove(account.id(), provider)) {
                return;
            }
            audit.record(new AuditEntry(AuditEntry.Category.SECURITY, "identity.disconnected", "user", account.id(),
                    null, Map.of("provider", provider)));
            outbound.tellAt(account, Event.IDENTITY_REMOVED, Map.of("Provider", Identities.nameOf(provider)));
        });
    }

    public Overview overview() {
        var caller = reauth.own();
        var account = caller.account();
        var pending = links.waiting(account.id(), EmailLinks.CHANGE, clock.instant());
        var factor = factors.status(account.id());
        return new Overview(passwords.has(account.id()), account.email(),
                account.email() != null && account.emailVerifiedAt() != null,
                pending.isEmpty() ? null : pending.getFirst().email(), account.phone(),
                reauth.recentlySignedIn(caller.principal()),
                new Overview.TwoStep(factor.enabled(), factor.enabledAt(), factor.recoveryCodesLeft()),
                identities.list(account.id()), providers.offered());
    }

    private static ApiException factorProblem(FactorException e) {
        return switch (e.reason()) {
            case WRONG_CODE -> ApiException.field(ErrorCode.INVALID_CODE, "code", Message.WRONG_FACTOR_CODE);
            case ON_ALREADY -> ApiException.of(ErrorCode.CONFLICT, Message.FACTOR_ON);
            case NOT_ON -> ApiException.of(ErrorCode.CONFLICT, Message.FACTOR_OFF);
            case SETUP_EXPIRED -> ApiException.of(ErrorCode.LINK_EXPIRED, Message.SETUP_EXPIRED);
        };
    }

    /** Makes the secret an authenticator app is set up with. */
    public FactorService.Enrollment setUpTwoStep(String currentPassword) {
        var account = reauth.proven(currentPassword).account();
        // The name the app lists the account under.
        var name = account.email() != null ? account.email()
                : account.phone() != null ? account.phone() : account.displayName();
        try {
            return factors.setUp(account.id(), platform.workspaceName(), name);
        } catch (FactorException e) {
            throw factorProblem(e);
        }
    }

    /**
     * Switches the second step on once a code proves the app, signs the other devices out, and returns the recovery
     * codes. Starting the setup is what asked for the password.
     */
    public List<String> turnOnTwoStep(String code) {
        var caller = reauth.own();
        var account = caller.account();
        limits.hit(AuthLimits.FACTOR_TRIES, account.id().toString());
        List<String> codes;
        try {
            codes = transaction.execute(status -> {
                var made = factors.enable(account.id(), code);
                sessions.endOthers(account.id(), caller.principal().sessionId(), SessionService.CREDENTIALS_CHANGED);
                outbound.tellAt(account, Event.TWO_STEP_ON, Map.of());
                return made;
            });
        } catch (FactorException e) {
            throw factorProblem(e);
        }
        limits.reset(AuthLimits.FACTOR_TRIES, account.id().toString());
        return codes;
    }

    /** The password and a code: what turning the second step off, or replacing its recovery codes, takes. */
    private Account secondProof(String currentPassword, String code) {
        var account = reauth.proven(currentPassword).account();
        limits.hit(AuthLimits.FACTOR_TRIES, account.id().toString());
        try {
            factors.verify(account.id(), code);
        } catch (FactorException e) {
            throw factorProblem(e);
        }
        limits.reset(AuthLimits.FACTOR_TRIES, account.id().toString());
        return account;
    }

    public void turnOffTwoStep(String currentPassword, String code) {
        var account = secondProof(currentPassword, code);
        transaction.executeWithoutResult(status -> {
            factors.disable(account.id());
            outbound.tellAt(account, Event.TWO_STEP_OFF, Map.of());
        });
    }

    public List<String> newRecoveryCodes(String currentPassword, String code) {
        var account = secondProof(currentPassword, code);
        try {
            return factors.newRecoveryCodes(account.id());
        } catch (FactorException e) {
            throw factorProblem(e);
        }
    }

    /** Refuses to remove someone others depend on. Part of the change that removes them. */
    private void mayLeave(UUID userId) {
        if (roles.isLastAdministrator(userId)) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.LAST_ADMINISTRATOR);
        }
        var owned = teams.ownedWithOthers(userId);
        if (!owned.isEmpty()) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.OWNS_TEAMS, Map.of("value1", String.join(", ", owned)));
        }
    }

    /** Closes the caller's account without deleting anything. An administrator can open it again. */
    public void deactivate(String currentPassword) {
        var account = reauth.proven(currentPassword).account();
        transaction.executeWithoutResult(status -> {
            mayLeave(account.id());
            users.deactivate(account.id());
            links.end(account.id(), EmailLinks.ADDRESS, clock.instant());
            links.end(account.id(), EmailLinks.CHANGE, clock.instant());
            links.end(account.id(), EmailLinks.RECOVERY, clock.instant());
            resets.endAll(account.id(), clock.instant());
            sessions.endAll(account.id(), SessionService.ACCOUNT_UNAVAILABLE);
        });
    }

    /**
     * Deletes the caller's account: what says who they were is removed, and their address and number become free. What
     * others rely on, such as the audit trail, keeps only the account's id.
     */
    public void delete(String currentPassword) {
        var account = reauth.proven(currentPassword).account();
        var id = account.id();
        transaction.executeWithoutResult(status -> {
            mayLeave(id);
            teams.leaveAll(id);
            // Everything kept about how the account was signed in to and what was sent to it.
            help.forget(account);
            users.erase(id);
        });
    }
}
