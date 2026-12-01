package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.auth.dto.InvitationOffer;
import com.mytechbytes.starterkit.auth.entity.PlatformInvitation;
import com.mytechbytes.starterkit.auth.repository.PlatformInvitationRepository;
import com.mytechbytes.starterkit.common.crypto.PasswordHasher;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Invitations to the application: how someone an administrator added takes up their account. */
@Service
public class PlatformInvitations {

    /** How long an invitation can be taken up. */
    private static final int DAYS = 7;
    private static final String KIND = "invitation";

    private final PlatformInvitationRepository invitations;
    private final UserService users;
    private final RoleService roles;
    private final PlatformSettings platform;
    private final Passwords passwords;
    private final Onboarding onboarding;
    private final SignIns signIns;
    private final AuthLimits limits;
    private final Outbound outbound;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;

    PlatformInvitations(PlatformInvitationRepository invitations, UserService users, RoleService roles,
            PlatformSettings platform, Passwords passwords, Onboarding onboarding, SignIns signIns, AuthLimits limits,
            Outbound outbound, AuditRecorder audit, TransactionTemplate transaction, Clock clock) {
        this.invitations = invitations;
        this.users = users;
        this.roles = roles;
        this.platform = platform;
        this.passwords = passwords;
        this.onboarding = onboarding;
        this.signIns = signIns;
        this.limits = limits;
        this.outbound = outbound;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    /**
     * Sends an invited account's person a link to take it up, replacing any sent before. An inviter of null means
     * whoever runs the server: the message then names the workspace. It checks no permission: callers decide who may.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void invite(Account account, UUID inviter) {
        if (account.status() != AccountStatus.INVITED || account.email() == null) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.NOT_AWAITING_INVITATION);
        }
        limits.hit(AuthLimits.MAIL_TO_ADDRESS, limits.subject(KIND, account.email().toLowerCase(Locale.ROOT)));
        var from = inviter == null ? platform.workspaceName()
                : users.find(inviter).map(Account::displayName).orElseGet(platform::workspaceName);
        var role = roles.platformRole(account.id()).map(held -> held.name()).orElse("");
        var token = Tokens.next();
        var now = clock.instant();
        var lifetime = Duration.ofDays(DAYS);
        invitations.end(account.id(), now);
        invitations.save(new PlatformInvitation(Ids.next(), account.id(), inviter, Tokens.hash(token), now,
                now.plus(lifetime)));
        audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, "user.invited", "user", account.id()));
        outbound.send(Channel.EMAIL, account.email(), account.id(), Event.ACCOUNT_INVITATION,
                Map.of("Name", account.displayName(), "Inviter", from, "Role", role, "Days", String.valueOf(DAYS),
                        "Link", outbound.link("/accept-invitation", token)),
                lifetime, account);
    }

    private static ApiException spentLink() {
        return ApiException.of(ErrorCode.LINK_EXPIRED, Message.LINK_SPENT);
    }

    private record Found(PlatformInvitation invitation, Account account) {
    }

    private Found find(String token) {
        limits.hit(AuthLimits.LINKS, AuthLimits.caller());
        var invitation = invitations.findOpen(Tokens.hash(token == null ? "" : token), clock.instant())
                .orElseThrow(PlatformInvitations::spentLink);
        var account = users.find(invitation.userId())
                .filter(found -> found.status() == AccountStatus.INVITED && found.email() != null)
                .orElseThrow(PlatformInvitations::spentLink);
        return new Found(invitation, account);
    }

    /** Whom a link invites. */
    public InvitationOffer check(String token) {
        var account = find(token).account();
        return new InvitationOffer(account.email(), account.displayName(),
                roles.platformRole(account.id()).map(held -> held.name()).orElse(""));
    }

    /**
     * Takes up an invited account with a name and a password, and signs its person in. Registration being closed does
     * not stop it: an administrator asked for this person.
     */
    public AuthResult accept(String token, String name, String password, boolean acceptTerms) {
        var problems = new LinkedHashMap<String, Message>();
        var given = name == null ? "" : name.strip();
        var length = given.codePointCount(0, given.length());
        if (length == 0 || length > 80) {
            problems.put("name", Message.ENTER_YOUR_NAME);
        }
        if (!PasswordHasher.acceptable(password)) {
            problems.put("password", Message.PASSWORD_LENGTH);
        }
        if (!acceptTerms) {
            problems.put("acceptTerms", Message.ACCEPT_TERMS);
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalid(problems);
        }
        var found = find(token);
        var account = found.account();
        var hash = passwords.hash(password);
        var taken = transaction.execute(status -> Acting.as(account.id(), () -> {
            if (invitations.accept(found.invitation().id(), clock.instant()) == 0
                    || !users.acceptInvitation(account.id(), given)) {
                throw spentLink();
            }
            passwords.store(account.id(), hash);
            onboarding.consent(account);
            var active = users.find(account.id()).orElseThrow();
            onboarding.welcome(active);
            return active;
        }));
        return signIns.complete(taken, AuthMethod.PASSWORD, false, taken.email(), null);
    }
}
