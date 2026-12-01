package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.entity.PasswordReset;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.auth.repository.PasswordResetRepository;
import com.mytechbytes.starterkit.common.crypto.PasswordHasher;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Choosing a new password through a link sent by email. */
@Service
public class RecoveryService {

    private static final Duration LIFETIME = Duration.ofHours(1);

    private final UserService users;
    private final Passwords passwords;
    private final Onboarding onboarding;
    private final PasswordResetRepository resets;
    private final EmailLinkRepository links;
    private final SessionService sessions;
    private final AuditRecorder audit;
    private final AuthLimits limits;
    private final Outbound outbound;
    private final Humans humans;
    private final TransactionTemplate transaction;
    private final Clock clock;

    RecoveryService(UserService users, Passwords passwords, Onboarding onboarding, PasswordResetRepository resets,
            EmailLinkRepository links, SessionService sessions, AuditRecorder audit, AuthLimits limits,
            Outbound outbound, Humans humans, TransactionTemplate transaction, Clock clock) {
        this.humans = humans;
        this.users = users;
        this.passwords = passwords;
        this.onboarding = onboarding;
        this.resets = resets;
        this.links = links;
        this.sessions = sessions;
        this.audit = audit;
        this.limits = limits;
        this.outbound = outbound;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Which accounts a password link is for: those in use, and registrations not yet confirmed. */
    private static boolean mayReset(Account account) {
        return account.email() != null
                && (account.status() == AccountStatus.ACTIVE || account.status() == AccountStatus.PENDING);
    }

    /** Emails a link for choosing a new password. It answers the same for any address. */
    public void forgot(String email, String captcha) {
        limits.hit(AuthLimits.MAIL_REQUESTS, AuthLimits.caller());
        var address = EmailAddresses.normalize(email).orElseThrow(
                () -> ApiException.invalid(Map.of("email", Message.ENTER_VALID_EMAIL), Message.ENTER_VALID_EMAIL));
        humans.messageAsked(Humans.EMAIL, captcha);
        if (!limits.maySend("reset", address)) {
            return;
        }
        transaction.executeWithoutResult(status -> users.findByEmail(address).filter(RecoveryService::mayReset)
                .ifPresent(this::send));
    }

    /** Replaces any earlier password link of an account and emails a new one. */
    void send(Account account) {
        var token = Tokens.next();
        var now = clock.instant();
        resets.endAll(account.id(), now);
        resets.save(new PasswordReset(Ids.next(), account.id(), Tokens.hash(token), now, now.plus(LIFETIME)));
        outbound.send(Channel.EMAIL, account.email(), account.id(), Event.RESET_PASSWORD,
                Map.of("Name", account.displayName(), "Link", outbound.link("/reset-password", token)), LIFETIME,
                account);
    }

    private static ApiException spentLink() {
        return ApiException.of(ErrorCode.LINK_EXPIRED, Message.LINK_SPENT);
    }

    private record Found(PasswordReset reset, Account account) {
    }

    private Found find(String token) {
        limits.hit(AuthLimits.LINKS, AuthLimits.caller());
        var reset = resets.findWorking(Tokens.hash(token == null ? "" : token), clock.instant())
                .orElseThrow(RecoveryService::spentLink);
        var account = users.find(reset.userId()).filter(RecoveryService::mayReset)
                .orElseThrow(RecoveryService::spentLink);
        return new Found(reset, account);
    }

    /** Whose password a link changes. */
    public String check(String token) {
        return find(token).account().email();
    }

    /**
     * Sets a new password and signs every device out. Following the link shows the address is the person's. If that had
     * never been shown before, whoever made the account may be someone else: what they could sign in with is removed.
     */
    public void reset(String token, String password) {
        if (!PasswordHasher.acceptable(password)) {
            throw ApiException.invalid(Map.of("password", Message.PASSWORD_LENGTH), Message.PASSWORD_LENGTH);
        }
        var found = find(token);
        var account = found.account();
        var hash = passwords.hash(password);
        var email = account.email();
        transaction.executeWithoutResult(status -> Acting.as(account.id(), () -> {
            if (resets.use(found.reset().id(), clock.instant()) == 0) {
                throw spentLink();
            }
            if (account.emailVerifiedAt() == null) {
                users.removePhone(account.id());
            }
            passwords.store(account.id(), hash);
            if (account.status() == AccountStatus.PENDING) {
                onboarding.activate(account);
            }
            users.markEmailVerified(account.id(), email);
            links.end(account.id(), EmailLinks.REGISTRATION, clock.instant());
            sessions.endAll(account.id(), SessionService.PASSWORD_RESET);
            audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, "password.reset", "user", account.id()));
            outbound.tell(account.id(), Event.PASSWORD_CHANGED, Map.of("Devices", "every device was"), "");
        }));
        // The owner of the address may sign in at once, whatever guesses locked it.
        var key = email.toLowerCase(Locale.ROOT);
        limits.reset(AuthLimits.LOCK_EVERYWHERE, limits.subject(key));
        limits.reset(AuthLimits.LOCK_FROM_ONE_ADDRESS, limits.subject(key, AuthLimits.caller()));
    }
}
