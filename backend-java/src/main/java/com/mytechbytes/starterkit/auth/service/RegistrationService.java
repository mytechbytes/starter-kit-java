package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Optional;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.auth.dto.Details;
import com.mytechbytes.starterkit.auth.dto.Outcome;
import com.mytechbytes.starterkit.auth.entity.EmailLink;
import com.mytechbytes.starterkit.auth.repository.EmailLinkRepository;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.crypto.PasswordHasher;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integration.oauth.ExternalIdentity;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.teams.service.TeamInvitations;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.AddressTaken;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Joining: by email and password, or after proving a number or a provider identity. */
@Service
public class RegistrationService {

    static final String REGISTRATION = "registration";
    static final Duration REGISTRATION_LIFETIME = Duration.ofMinutes(30);
    static final String MAIL_KIND = "registration";

    /** Someone who has proved who they are but has no account yet. */
    record Waiting(AuthMethod method, String phone, ExternalIdentity identity, boolean remember, String next) {

        /** The address the provider vouches for, which cannot be changed while joining; "" if none. */
        String provenEmail() {
            return identity != null && identity.emailVerified() && identity.email() != null ? identity.email() : "";
        }
    }

    /** What the screen asks for the rest of. */
    public record Pending(String method, String phone, String email, boolean emailLocked, String firstName,
            String lastName) {
    }

    private final PlatformSettings platform;
    private final UserService users;
    private final Passwords passwords;
    private final Onboarding onboarding;
    private final EmailLinks emailLinks;
    private final EmailLinkRepository links;
    private final Identities identities;
    private final SignIns signIns;
    private final AuthLimits limits;
    private final PendingStore pending;
    private final FeatureFlags features;
    private final Humans humans;
    private final EmailChanges emailChanges;
    private final TeamInvitations invitations;
    private final Takeover recovery;
    private final TransactionTemplate transaction;
    private final Clock clock;

    RegistrationService(PlatformSettings platform, UserService users, Passwords passwords, Onboarding onboarding,
            EmailLinks emailLinks, EmailLinkRepository links, Identities identities, SignIns signIns, AuthLimits limits,
            PendingStore pending, FeatureFlags features, Humans humans, EmailChanges emailChanges,
            TeamInvitations invitations, Takeover recovery, TransactionTemplate transaction, Clock clock) {
        this.recovery = recovery;
        this.invitations = invitations;
        this.humans = humans;
        this.emailChanges = emailChanges;
        this.platform = platform;
        this.users = users;
        this.passwords = passwords;
        this.onboarding = onboarding;
        this.emailLinks = emailLinks;
        this.links = links;
        this.identities = identities;
        this.signIns = signIns;
        this.limits = limits;
        this.pending = pending;
        this.features = features;
        this.transaction = transaction;
        this.clock = clock;
    }

    private static ApiException closed() {
        return ApiException.of(ErrorCode.REGISTRATION_CLOSED, Message.REGISTRATION_CLOSED);
    }

    private static ApiException emailTaken() {
        return ApiException.field(ErrorCode.CONFLICT, "email", Message.EMAIL_IN_USE);
    }

    private LinkedHashMap<String, Message> check(Details details, boolean emailNeeded) {
        var required = platform.registrationRequiredFields();
        var problems = new LinkedHashMap<String, Message>();
        field(problems, "firstName", details.firstName(), Message.ENTER_FIRST_NAME, true);
        field(problems, "lastName", details.lastName(), Message.ENTER_LAST_NAME, required.contains("lastName"));
        field(problems, "company", details.company(), Message.ENTER_COMPANY, required.contains("company"));
        field(problems, "jobTitle", details.jobTitle(), Message.ENTER_JOB_TITLE, required.contains("jobTitle"));
        if (details.country().isEmpty()) {
            if (required.contains("country")) {
                problems.put("country", Message.CHOOSE_COUNTRY);
            }
        } else if (!details.country().matches("[A-Z]{2}")) {
            problems.put("country", Message.CHOOSE_COUNTRY);
        }
        if (details.email().isEmpty()) {
            if (emailNeeded || required.contains("email")) {
                problems.put("email", Message.ENTER_EMAIL);
            }
        } else if (EmailAddresses.normalize(details.email()).isEmpty()) {
            problems.put("email", Message.ENTER_VALID_EMAIL);
        }
        if (!details.acceptTerms()) {
            problems.put("acceptTerms", Message.ACCEPT_TERMS);
        }
        return problems;
    }

    private static void field(LinkedHashMap<String, Message> problems, String name, String value, Message missing,
            boolean needed) {
        if (value.isEmpty() && needed) {
            problems.put(name, missing);
        } else if (value.codePointCount(0, value.length()) > 80) {
            problems.put(name, Message.MAX_80);
        }
    }

    private record Registered(Account made, boolean awaiting) {
    }

    /**
     * Makes an account that signs in with an email address and password.
     *
     * <p>Where addresses must be confirmed, the answer is the same whether or not the address has an account: only its
     * owner learns which, by email. An account never confirmed takes the details of the newest registration, and
     * confirming asks for the password, so that nobody can prepare an account for someone else's address and share it.
     */
    public AuthResult register(Details details, String password, String captcha) {
        limits.hit(AuthLimits.REGISTER, AuthLimits.caller());
        if (!platform.allowRegistration()) {
            throw closed();
        }
        var problems = check(details, true);
        if (!PasswordHasher.acceptable(password)) {
            problems.put("password", Message.PASSWORD_LENGTH);
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalid(problems);
        }
        // After what the person can put right, so that a mistake does not spend the check.
        humans.require(Humans.REGISTER, captcha);
        var verify = platform.requireEmailVerification();
        // Done before looking for the account, so that both answers take as long.
        var hash = passwords.hash(password);
        var email = EmailAddresses.normalize(details.email()).orElseThrow();

        Registered registered;
        try {
            registered = transaction.execute(status -> {
                var existing = users.findByEmail(email);
                if (existing.isPresent() && existing.get().status() == AccountStatus.PENDING) {
                    var account = existing.get();
                    // Beyond a few messages an hour nothing changes: the newest link sent must keep working, and
                    // nobody's inbox can be filled.
                    if (limits.maySend(MAIL_KIND, email)) {
                        Acting.as(account.id(), () -> {
                            users.replaceDetails(account.id(), new com.mytechbytes.starterkit.users.dto.NewAccount(email, false,
                                    AccountStatus.PENDING, details.firstName(), details.lastName(), "",
                                    details.jobTitle(), details.company(), details.country(), "", null, null));
                            passwords.store(account.id(), hash);
                            onboarding.consent(account);
                            emailLinks.send(users.find(account.id()).orElseThrow(), email, EmailLinks.REGISTRATION);
                        });
                    }
                    return new Registered(null, true);
                }
                if (existing.isPresent()) {
                    if (!verify) {
                        throw emailTaken();
                    }
                    if (limits.maySend(MAIL_KIND, email)) {
                        emailLinks.sendAccountExists(existing.get());
                    }
                    return new Registered(null, true);
                }
                var account = onboarding.create(email, false,
                        verify ? AccountStatus.PENDING : AccountStatus.ACTIVE, "", details);
                Acting.as(account.id(), () -> {
                    passwords.store(account.id(), hash);
                    if (verify) {
                        limits.maySend(MAIL_KIND, email);
                    }
                    emailLinks.send(account, email, verify ? EmailLinks.REGISTRATION : EmailLinks.ADDRESS);
                });
                return new Registered(account, verify);
            });
        } catch (AddressTaken e) {
            // Someone registered the same address a moment ago.
            if (verify) {
                return AuthResult.of(Outcome.VERIFICATION_REQUIRED);
            }
            throw emailTaken();
        }
        if (registered.awaiting()) {
            return AuthResult.of(Outcome.VERIFICATION_REQUIRED);
        }
        return signIns.complete(registered.made(), AuthMethod.PASSWORD, false, email, null);
    }

    private static ApiException spentLink() {
        return ApiException.of(ErrorCode.LINK_EXPIRED, Message.LINK_SPENT);
    }

    private record Found(EmailLink link, Account account) {
    }

    /** A working link and its account. */
    private Found emailLink(String token) {
        limits.hit(AuthLimits.LINKS, AuthLimits.caller());
        var link = links.findWorking(Tokens.hash(token == null ? "" : token), clock.instant())
                .orElseThrow(RegistrationService::spentLink);
        var wanted = link.purpose().equals(EmailLinks.REGISTRATION) ? AccountStatus.PENDING : AccountStatus.ACTIVE;
        var account = users.find(link.userId()).filter(found -> found.status() == wanted)
                .orElseThrow(RegistrationService::spentLink);
        return new Found(link, account);
    }

    /** Whose address a link confirms, and for what. */
    public com.mytechbytes.starterkit.auth.dto.Responses.EmailLink checkLink(String token) {
        var found = emailLink(token);
        return new com.mytechbytes.starterkit.auth.dto.Responses.EmailLink(found.link().email(), found.link().purpose());
    }

    /**
     * Follows an emailed link. For a registration it takes the password and signs the person in; for an address it
     * needs them signed in to the account already.
     */
    public AuthResult verifyEmail(String token, String password, boolean remember) {
        var found = emailLink(token);
        var link = found.link();
        var account = found.account();
        if (link.purpose().equals(EmailLinks.RECOVERY)) {
            return recover(link, account, password, remember);
        }
        var registration = link.purpose().equals(EmailLinks.REGISTRATION);
        if (registration) {
            limits.hit(AuthLimits.VERIFY_TRIES, link.id().toString());
            if (!passwords.matches(account.id(), password == null ? "" : password)) {
                throw ApiException.invalid(java.util.Map.of("password", Message.NOT_THE_PASSWORD),
                        Message.NOT_THE_PASSWORD);
            }
        } else {
            var who = Principal.current().orElseThrow(ApiException::unauthorized);
            if (!who.userId().equals(account.id())) {
                throw ApiException.of(ErrorCode.FORBIDDEN, Message.OTHER_ACCOUNT_LINK);
            }
        }
        Optional<Account> activated = transaction.execute(status -> {
            if (links.use(link.id(), clock.instant()) == 0) {
                throw spentLink();
            }
            if (registration) {
                return Acting.as(account.id(), () -> {
                    var active = onboarding.activate(account);
                    users.markEmailVerified(account.id(), link.email());
                    return Optional.of(users.find(active.id()).orElseThrow());
                });
            }
            if (link.purpose().equals(EmailLinks.CHANGE)) {
                try {
                    emailChanges.apply(account, link.email());
                } catch (AddressTaken e) {
                    throw ApiException.of(ErrorCode.CONFLICT, Message.ADDRESS_NOW_USED);
                }
                return Optional.empty();
            }
            try {
                var done = account.email() == null ? users.attachVerifiedEmail(account.id(), link.email())
                        : users.markEmailVerified(account.id(), link.email());
                if (!done) {
                    // The account has changed its address since the link was sent.
                    throw spentLink();
                }
            } catch (AddressTaken e) {
                throw ApiException.of(ErrorCode.CONFLICT, Message.ADDRESS_NOW_USED);
            }
            return Optional.empty();
        });
        if (activated.isEmpty()) {
            return new AuthResult(Outcome.VERIFIED, account.id(), null, null);
        }
        return signIns.complete(activated.get(), AuthMethod.PASSWORD, remember, link.email(), null);
    }

    /**
     * Follows a recovery link: the account takes the address and the password chosen, and every other way of signing in
     * to it that might be what was lost, or what someone else holds, is taken away.
     */
    private AuthResult recover(EmailLink link, Account account, String password, boolean remember) {
        if (!PasswordHasher.acceptable(password)) {
            throw ApiException.invalid(java.util.Map.of("password", Message.PASSWORD_LENGTH), Message.PASSWORD_LENGTH);
        }
        var hash = passwords.hash(password);
        var recovered = transaction.execute(status -> Acting.as(account.id(), () -> {
            if (links.use(link.id(), clock.instant()) == 0) {
                throw spentLink();
            }
            try {
                emailChanges.apply(account, link.email());
            } catch (AddressTaken e) {
                throw ApiException.of(ErrorCode.CONFLICT, Message.ADDRESS_NOW_USED);
            }
            recovery.takeOver(account.id(), hash);
            return users.find(account.id()).orElseThrow();
        }));
        return signIns.complete(recovered, AuthMethod.PASSWORD, remember, link.email(), null);
    }

    /** Sends a new confirmation link to a registration still waiting. It answers the same for every address. */
    public void resend(String email, String captcha) {
        limits.hit(AuthLimits.MAIL_REQUESTS, AuthLimits.caller());
        var address = EmailAddresses.normalize(email).orElseThrow(
                () -> ApiException.invalid(java.util.Map.of("email", Message.ENTER_VALID_EMAIL),
                        Message.ENTER_VALID_EMAIL));
        humans.messageAsked(Humans.EMAIL, captcha);
        transaction.executeWithoutResult(status -> users.findByEmail(address)
                .filter(account -> account.status() == AccountStatus.PENDING)
                .ifPresent(account -> {
                    if (limits.maySend(MAIL_KIND, address)) {
                        Acting.as(account.id(),
                                () -> emailLinks.send(account, account.email(), EmailLinks.REGISTRATION));
                    }
                }));
    }

    /**
     * Makes an account for someone who holds an invitation sent to an address that has none, joins them to the team and
     * signs them in. The address is the invitation's, and following its link has shown it is theirs.
     */
    public AuthResult registerInvited(String token, Details given, String password) {
        limits.hit(AuthLimits.REGISTER, AuthLimits.caller());
        var offer = invitations.look(token);
        // Whoever holds the link learns no more than that it invites an address, which the link itself shows them.
        if (!platform.allowRegistration()) {
            throw closed();
        }
        var details = given.withEmail(offer.email());
        var problems = check(details, true);
        if (!PasswordHasher.acceptable(password)) {
            problems.put("password", Message.PASSWORD_LENGTH);
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalid(problems);
        }
        var hash = passwords.hash(password);
        Account made;
        try {
            made = transaction.execute(status -> {
                var claimed = invitations.claim(token);
                var existing = users.findByEmail(claimed.email());
                if (existing.isPresent() && existing.get().status() == AccountStatus.PENDING) {
                    // Never confirmed, so nobody has shown it is theirs. This person just has.
                    users.discardPending(existing.get().id());
                } else if (existing.isPresent()) {
                    throw haveAccount();
                }
                var account = onboarding.create(claimed.email(), true, AccountStatus.ACTIVE, "", details);
                return Acting.as(account.id(), () -> {
                    passwords.store(account.id(), hash);
                    invitations.accept(token);
                    return account;
                });
            });
        } catch (AddressTaken e) {
            throw haveAccount();
        }
        return signIns.complete(made, AuthMethod.PASSWORD, false, offer.email(), null);
    }

    private static ApiException haveAccount() {
        return ApiException.of(ErrorCode.CONFLICT, Message.HAVE_ACCOUNT);
    }

    /** Keeps someone who proved who they are until they have said the rest. */
    AuthResult await(Waiting waiting) {
        var token = pending.put(REGISTRATION, waiting, REGISTRATION_LIFETIME);
        return new AuthResult(Outcome.REGISTRATION_REQUIRED, null, null, token);
    }

    private Waiting waiting(String token) {
        return pending.get(REGISTRATION, token, Waiting.class).orElseThrow(
                () -> ApiException.of(ErrorCode.LINK_EXPIRED, Message.SIGNUP_EXPIRED));
    }

    public Pending pendingRegistration(String token) {
        var waiting = waiting(token);
        var identity = waiting.identity();
        return new Pending(waiting.method().stored(), waiting.phone(),
                identity == null || identity.email() == null ? "" : identity.email(),
                identity != null && !waiting.provenEmail().isEmpty(),
                identity == null ? "" : identity.firstName(), identity == null ? "" : identity.lastName());
    }

    private static void allow(FeatureFlags features, AuthMethod method) {
        features.require(method == AuthMethod.OTP ? FeatureFlags.MOBILE_SIGN_IN : FeatureFlags.SOCIAL_SIGN_IN);
    }

    /**
     * Makes the account of someone who proved their number or provider identity. An address that has not been proved is
     * not given to the account: a link is sent to it, and it is attached when the person follows the link while signed
     * in; if another account uses it, its owner is told instead.
     */
    public AuthResult complete(String token, Details given) {
        var waiting = waiting(token);
        allow(features, waiting.method());
        limits.hit(AuthLimits.REGISTER, AuthLimits.caller());
        if (!platform.allowRegistration()) {
            throw closed();
        }
        var proven = waiting.provenEmail();
        var details = proven.isEmpty() ? given : given.withEmail(proven);
        var problems = check(details, false);
        if (!problems.isEmpty()) {
            throw ApiException.invalid(problems);
        }
        var identifier = waiting.identity() == null ? waiting.phone() : waiting.identity().subject();
        Account made;
        try {
            made = transaction.execute(status -> {
                if (!proven.isEmpty()) {
                    var existing = users.findByEmail(proven);
                    if (existing.isPresent() && existing.get().status() == AccountStatus.PENDING) {
                        users.discardPending(existing.get().id());
                    } else if (existing.isPresent()) {
                        throw ApiException.of(ErrorCode.CONFLICT, Message.EMAIL_NOW_USED);
                    }
                }
                var account = onboarding.create(proven, !proven.isEmpty(), AccountStatus.ACTIVE,
                        waiting.phone() == null ? "" : waiting.phone(), details);
                return Acting.as(account.id(), () -> {
                    if (waiting.identity() != null) {
                        identities.add(account, waiting.identity());
                    }
                    if (proven.isEmpty() && !details.email().isEmpty()) {
                        offerEmail(account, details.email());
                    }
                    return account;
                });
            });
        } catch (AddressTaken e) {
            throw ApiException.of(ErrorCode.CONFLICT,
                    e.phone() ? Message.SIGN_IN_EXISTS : Message.EMAIL_NOW_USED);
        } catch (Identities.Taken e) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.SIGN_IN_EXISTS);
        }
        // Spent only now, so that a mistake leaves it to be corrected.
        pending.take(REGISTRATION, token, Waiting.class);
        return signIns.complete(made, waiting.method(), waiting.remember(), identifier, null);
    }

    /** Sends the link that attaches an unproved address, or tells the address's owner of the attempt. */
    private void offerEmail(Account account, String email) {
        if (!limits.maySend(MAIL_KIND, email)) {
            return;
        }
        var existing = users.findByEmail(email);
        if (existing.isPresent() && existing.get().status() != AccountStatus.PENDING) {
            emailLinks.sendAccountExists(existing.get());
            return;
        }
        emailLinks.send(account, email, EmailLinks.ADDRESS);
    }
}
