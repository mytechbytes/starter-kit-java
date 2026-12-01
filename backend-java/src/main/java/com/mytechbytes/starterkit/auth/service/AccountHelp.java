package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.dto.Connection;
import com.mytechbytes.starterkit.auth.dto.ConsentView;
import com.mytechbytes.starterkit.auth.repository.CodeRecordRepository;
import com.mytechbytes.starterkit.auth.repository.ConsentRepository;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.auth.repository.PasswordResetRepository;
import com.mytechbytes.starterkit.auth.repository.PlatformInvitationRepository;
import com.mytechbytes.starterkit.auth.repository.UserPasskeyRepository;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.security.service.FactorService;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What administering an account asks of signing in. Nothing here asks who is acting: the administration module does,
 * before calling. Every change is part of the caller's.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AccountHelp {

    private final EmailLinks emailLinks;
    private final EmailLinkRepository links;
    private final PasswordResetRepository resets;
    private final PlatformInvitationRepository invitations;
    private final RecoveryService recovery;
    private final Passwords passwords;
    private final Identities identities;
    private final UserPasskeyRepository passkeys;
    private final ConsentRepository consents;
    private final FactorService factors;
    private final SessionService sessions;
    private final AuthLimits limits;
    private final Outbound outbound;
    private final AuditRecorder audit;
    private final Clock clock;
    private final CodeRecordRepository codes;
    private final Notifier notifier;

    AccountHelp(EmailLinks emailLinks, EmailLinkRepository links, PasswordResetRepository resets,
            PlatformInvitationRepository invitations, RecoveryService recovery, Passwords passwords,
            Identities identities, UserPasskeyRepository passkeys, ConsentRepository consents, FactorService factors,
            SessionService sessions, AuthLimits limits, Outbound outbound, AuditRecorder audit, Clock clock,
            CodeRecordRepository codes, Notifier notifier) {
        this.codes = codes;
        this.notifier = notifier;
        this.emailLinks = emailLinks;
        this.links = links;
        this.resets = resets;
        this.invitations = invitations;
        this.recovery = recovery;
        this.passwords = passwords;
        this.identities = identities;
        this.passkeys = passkeys;
        this.consents = consents;
        this.factors = factors;
        this.sessions = sessions;
        this.limits = limits;
        this.outbound = outbound;
        this.audit = audit;
        this.clock = clock;
    }

    /** Counts a message an administrator causes to an address, and refuses beyond the limit. */
    private void mayMail(String kind, String email) {
        limits.hit(AuthLimits.MAIL_TO_ADDRESS, limits.subject(kind, email.toLowerCase(Locale.ROOT)));
    }

    private void record(String action, UUID userId) {
        audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, action, "user", userId));
    }

    /** Emails an account's person a link to choose a new password. Whoever asked for it learns nothing of it. */
    public void sendPasswordReset(Account account) {
        if (account.status() != AccountStatus.ACTIVE || account.email() == null) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.LINK_NEEDS_ACTIVE_ADDRESS);
        }
        mayMail("reset", account.email());
        record("user.password_reset_sent", account.id());
        recovery.send(account);
    }

    /** Sends the confirmation of a registration that is waiting once more. */
    public void sendConfirmation(Account account) {
        if (account.status() != AccountStatus.PENDING || account.email() == null) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.NOT_AWAITING_CONFIRMATION);
        }
        mayMail(RegistrationService.MAIL_KIND, account.email());
        emailLinks.send(account, account.email(), EmailLinks.REGISTRATION);
    }

    /**
     * Sends a link to an address an administrator gave for an account in use. The account keeps its address until its
     * own person, signed in, follows the link: nobody can move an account to an address of their choosing.
     */
    public void proposeEmail(Account account, String email) {
        limits.hit(AuthLimits.EMAIL_CHANGES, account.id().toString());
        mayMail("change", email);
        // Another account's address was refused already; the link is sent to this one.
        emailLinks.send(account, email, EmailLinks.CHANGE);
        record("email.change_requested", account.id());
    }

    /**
     * Emails a link to a new address for an account whose person cannot sign in, and tells the address in use. The
     * account is unchanged until the link is followed.
     */
    public void startRecovery(Account account, String email) {
        mayMail("recovery", email);
        emailLinks.send(account, email, EmailLinks.RECOVERY);
        outbound.tellAt(account, Event.RECOVERY_STARTED, Map.of("New", email));
    }

    /** Stops every link sent to an account from working. */
    public void endLinks(UUID userId) {
        var now = clock.instant();
        for (var purpose : new String[] {EmailLinks.REGISTRATION, EmailLinks.ADDRESS, EmailLinks.CHANGE,
                EmailLinks.RECOVERY}) {
            links.end(userId, purpose, now);
        }
        resets.endAll(userId, now);
        invitations.end(userId, now);
    }

    /**
     * Removes what is kept about how an account was signed in to and what was sent to it, before the account itself is
     * erased.
     */
    public void forget(Account account) {
        var id = account.id();
        identities.removeAll(id);
        passkeys.removeAll(id);
        passwords.remove(id);
        factors.disable(id);
        sessions.erase(id);
        links.removeAll(id);
        resets.removeAll(id);
        invitations.removeAll(id);
        codes.removeAll(id, account.phone() == null ? "" : account.phone());
        consents.forgetAddresses(id);
        notifier.erase(id);
    }

    /** Removes everything an account being deleted could be signed in with. */
    public void close(UUID userId) {
        endLinks(userId);
        identities.removeAll(userId);
        passkeys.removeAll(userId);
        passwords.remove(userId);
        factors.disable(userId);
        sessions.endAll(userId, SessionService.ACCOUNT_UNAVAILABLE);
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public java.util.List<Connection> connections(UUID userId) {
        return identities.list(userId);
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public java.util.List<ConsentView> consents(UUID userId) {
        return consents.of(userId).stream().map(row -> new ConsentView((String) row[0], (String) row[1],
                NativePage.moment(row[2]))).toList();
    }
}
