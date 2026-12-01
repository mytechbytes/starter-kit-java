package com.mytechbytes.starterkit.auth.service;

import java.nio.ByteBuffer;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.auth.dto.Ceremony;
import com.mytechbytes.starterkit.auth.dto.PasskeyInfo;
import com.mytechbytes.starterkit.auth.entity.UserPasskey;
import com.mytechbytes.starterkit.auth.repository.UserPasskeyRepository;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.id.Rows;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integration.passkey.PasskeyCeremonies;
import com.mytechbytes.starterkit.integration.passkey.WebAuthnCeremonies;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Passkeys: a way to sign in, and a second step. The device holding one makes sure of its user before it answers, so a
 * sign-in with a passkey asks for no code besides.
 */
@Service
public class PasskeyService {

    private static final Logger LOG = LoggerFactory.getLogger(PasskeyService.class);
    /** How many an account may have. */
    private static final int MOST = 10;
    private static final String NEW = "passkey_new";
    private static final String SIGN_IN = "passkey_sign_in";
    private static final String STEP = "passkey_step";

    /** A question waiting for its answer. userId is null where anyone may answer. */
    record Asked(UUID userId, String state) {
    }

    private final PasskeyCeremonies ceremonies;
    private final PasskeyStore store;
    private final UserPasskeyRepository passkeys;
    private final PendingStore pending;
    private final FeatureFlags features;
    private final UserService users;
    private final Reauth reauth;
    private final WaysIn ways;
    private final Challenges challenges;
    private final SignIns signIns;
    private final AuthLimits limits;
    private final Outbound outbound;
    private final AuditRecorder audit;
    private final JsonMapper json;
    private final TransactionTemplate transaction;
    private final Clock clock;

    PasskeyService(PasskeyCeremonies ceremonies, PasskeyStore store, UserPasskeyRepository passkeys,
            PendingStore pending, FeatureFlags features, UserService users, Reauth reauth, WaysIn ways,
            Challenges challenges, SignIns signIns, AuthLimits limits, Outbound outbound, AuditRecorder audit,
            JsonMapper json, TransactionTemplate transaction, Clock clock) {
        this.ceremonies = ceremonies;
        this.store = store;
        this.passkeys = passkeys;
        this.pending = pending;
        this.features = features;
        this.users = users;
        this.reauth = reauth;
        this.ways = ways;
        this.challenges = challenges;
        this.signIns = signIns;
        this.limits = limits;
        this.outbound = outbound;
        this.audit = audit;
        this.json = json;
        this.transaction = transaction;
        this.clock = clock;
    }

    public boolean usable() {
        return store.usable();
    }

    private void requireUsable() {
        if (!store.usable()) {
            throw FeatureFlags.off();
        }
    }

    private static ApiException askedLongAgo() {
        return ApiException.of(ErrorCode.LINK_EXPIRED, Message.TOOK_TOO_LONG);
    }

    private static ApiException tooMany() {
        return ApiException.of(ErrorCode.CONFLICT, Message.TOO_MANY_PASSKEYS);
    }

    private Ceremony ask(String kind, UUID userId, PasskeyCeremonies.Question question) {
        var token = pending.put(kind, new Asked(userId, question.state()), WebAuthnCeremonies.LIFETIME);
        return new Ceremony(token, question.options());
    }

    /** Takes a question back, so that it is answered once. */
    private Asked answered(String kind, String token) {
        return pending.take(kind, token, Asked.class).orElseThrow(PasskeyService::askedLongAgo);
    }

    private static byte[] handle(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits())
                .array();
    }

    /** A person as their passkeys know them. */
    private PasskeyCeremonies.Person person(Account account) {
        // What the device lists the passkey under: whatever the person signs in with.
        var name = account.email() != null ? account.email()
                : account.phone() != null ? account.phone() : account.displayName();
        var held = store.of(account.id()).stream().map(p -> new PasskeyCeremonies.Credential(p.credentialId(),
                json.writeValueAsString(p.credential()), p.synced())).toList();
        return new PasskeyCeremonies.Person(handle(account.id()), name, account.displayName(), held);
    }

    private Map<String, Object> asMap(String data) {
        return json.readValue(data, new TypeReference<Map<String, Object>>() { });
    }

    public List<PasskeyInfo> list() {
        var caller = reauth.own();
        return listOf(caller.account().id());
    }

    List<PasskeyInfo> listOf(UUID userId) {
        return store.of(userId).stream().map(p -> new PasskeyInfo(p.id(), p.name(), p.synced(), p.createdAt(),
                p.lastUsedAt())).toList();
    }

    /** Asks the caller's browser to make a passkey. Adding a way in asks who is there. */
    public Ceremony begin(String currentPassword) {
        requireUsable();
        var account = reauth.proven(currentPassword).account();
        if (store.of(account.id()).size() >= MOST) {
            throw tooMany();
        }
        return ask(NEW, account.id(), ceremonies.register(person(account)));
    }

    /** Keeps the passkey the caller's browser made. */
    public void add(String token, String name, String answer) {
        requireUsable();
        var account = reauth.own().account();
        var tidy = name == null ? "" : String.join(" ", name.strip().split("\\s+"));
        if (tidy.isEmpty() || tidy.codePointCount(0, tidy.length()) > 60) {
            throw ApiException.invalid(Map.of("name", Message.MAX_60_NAME), Message.MAX_60_NAME);
        }
        var asked = answered(NEW, token);
        // Made for whoever asked, and for nobody who has signed in since.
        if (!account.id().equals(asked.userId())) {
            throw askedLongAgo();
        }
        if (store.of(account.id()).size() >= MOST) {
            throw tooMany();
        }
        PasskeyCeremonies.Credential made;
        try {
            made = ceremonies.registered(asked.state(), answer);
        } catch (PasskeyCeremonies.Rejected e) {
            LOG.warn("a new passkey was refused: {}", e.getMessage());
            throw ApiException.badRequest(Message.PASSKEY_NOT_ADDED);
        }
        var id = Ids.next();
        transaction.executeWithoutResult(status -> {
            try {
                passkeys.saveAndFlush(new UserPasskey(id, account.id(), tidy, made.id(), asMap(made.data()),
                        made.synced(), clock.instant()));
            } catch (DataIntegrityViolationException e) {
                if (Rows.brokenRule(e).orElse("").equals("user_passkeys_credential_key")) {
                    throw ApiException.of(ErrorCode.CONFLICT, Message.PASSKEY_ADDED_ALREADY);
                }
                throw e;
            }
            audit.record(new AuditEntry(AuditEntry.Category.SECURITY, "passkey.added", "user", account.id(), null,
                    Map.of("passkeyId", id.toString())));
            outbound.tellAt(account, Event.PASSKEY_ADDED, Map.of("Passkey", tidy));
        });
    }

    /** Removes one of the caller's passkeys, unless it is the only way in. */
    public void remove(UUID id, String currentPassword) {
        var account = reauth.proven(currentPassword).account();
        var held = store.of(account.id()).stream().filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(ApiException::notFound);
        ways.keepOne(account, WaysIn.PASSKEY + id);
        var name = held.name();
        transaction.executeWithoutResult(status -> {
            if (passkeys.remove(account.id(), id) == 0) {
                return;
            }
            audit.record(new AuditEntry(AuditEntry.Category.SECURITY, "passkey.removed", "user", account.id(), null,
                    Map.of("passkeyId", id.toString())));
            outbound.tellAt(account, Event.PASSKEY_REMOVED, Map.of("Passkey", name));
        });
    }

    /** Asks whoever is at the sign-in page for a passkey. */
    public Ceremony question() {
        requireUsable();
        limits.hit(AuthLimits.PASSKEYS, AuthLimits.caller());
        return ask(SIGN_IN, null, ceremonies.signIn());
    }

    private static String signedInAs(Account account) {
        return account.email() != null ? account.email().toLowerCase(Locale.ROOT)
                : account.phone() != null ? account.phone() : account.id().toString();
    }

    private static ApiException refused() {
        return ApiException.of(ErrorCode.INVALID_CREDENTIALS, Message.PASSKEY_REFUSED);
    }

    private interface Check {
        PasskeyCeremonies.Credential run() throws PasskeyCeremonies.Rejected, PasskeyCeremonies.Copied;
    }

    /**
     * Checks an answer. A passkey that holds is marked used; one that does not is recorded against the account it
     * claimed to be ({@code claimed} gives it, once the check has found one).
     */
    private void check(Check check, java.util.function.Supplier<Account> claimed, AuthMethod method) {
        PasskeyCeremonies.Credential used;
        try {
            used = check.run();
        } catch (PasskeyCeremonies.Copied e) {
            var account = claimed.get();
            Acting.as(account.id(), () -> audit.record(AuditEntry.of(AuditEntry.Category.SECURITY,
                    "passkey.refused_as_copied", "user", account.id())));
            throw ApiException.of(ErrorCode.INVALID_CREDENTIALS, Message.PASSKEY_COPIED);
        } catch (PasskeyCeremonies.Rejected e) {
            LOG.info("a passkey's answer was refused: {}", e.getMessage());
            var account = claimed.get();
            signIns.failed(account == null ? null : account.id(),
                    account == null ? "passkey" : signedInAs(account), method, "wrong_passkey");
            throw refused();
        }
        var userId = claimed.get().id();
        transaction.executeWithoutResult(status -> passkeys.of(userId).stream()
                .filter(p -> java.security.MessageDigest.isEqual(p.credentialId(), used.id()))
                .forEach(p -> p.used(asMap(used.data()), used.synced(), clock.instant())));
    }

    /** Signs in whoever answered with a passkey. */
    public AuthResult signIn(String token, String answer, boolean remember, String link) {
        requireUsable();
        limits.hit(AuthLimits.LOGIN, AuthLimits.caller());
        var asked = answered(SIGN_IN, token);
        var claimed = new Account[1];
        check(() -> ceremonies.signedIn(asked.state(), answer, bytes -> {
            if (bytes.length != 16) {
                return null;
            }
            var buffer = ByteBuffer.wrap(bytes);
            claimed[0] = users.find(new UUID(buffer.getLong(), buffer.getLong())).orElse(null);
            return claimed[0] == null ? null : person(claimed[0]);
        }), () -> claimed[0], AuthMethod.PASSKEY);
        var account = claimed[0];
        signIns.requireUsable(account, signedInAs(account), AuthMethod.PASSKEY);
        return signIns.open(account,
                new Challenges.Attempt(account.id(), AuthMethod.PASSKEY, remember, signedInAs(account), link), true);
    }

    /** Asks for one of the passkeys of whoever has passed the first step. */
    public Ceremony challengeQuestion(String challenge) {
        requireUsable();
        limits.hit(AuthLimits.PASSKEYS, AuthLimits.caller());
        var account = challenges.account(challenges.waiting(challenge));
        var person = person(account);
        if (person.credentials().isEmpty()) {
            throw ApiException.of(ErrorCode.CONFLICT, Message.NO_PASSKEY);
        }
        return ask(STEP, account.id(), ceremonies.confirm(person));
    }

    /** Takes the second step with a passkey. */
    public AuthResult completeChallenge(String challenge, String token, String answer) {
        requireUsable();
        var waiting = challenges.waiting(challenge);
        var account = challenges.account(waiting);
        limits.hit(AuthLimits.FACTOR_TRIES, waiting.userId().toString());
        var asked = answered(STEP, token);
        if (!account.id().equals(asked.userId())) {
            throw askedLongAgo();
        }
        signIns.requireUsable(account, waiting.identifier(), waiting.method());
        check(() -> ceremonies.confirmed(person(account), asked.state(), answer), () -> account, waiting.method());
        return signIns.open(account, challenges.take(challenge), true);
    }

    /** Removes every passkey of an account. Part of a larger change. */
    void removeAll(UUID userId) {
        passkeys.removeAll(userId);
    }
}
