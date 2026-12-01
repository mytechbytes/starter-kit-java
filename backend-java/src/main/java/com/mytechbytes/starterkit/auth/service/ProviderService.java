package com.mytechbytes.starterkit.auth.service;

import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.auth.dto.Outcome;
import com.mytechbytes.starterkit.auth.dto.Responses;
import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integration.oauth.ExternalIdentity;
import com.mytechbytes.starterkit.integration.oauth.IdentityProvider;
import com.mytechbytes.starterkit.integration.oauth.IdentityProviders;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Signing in through Google, Microsoft or Apple. */
@Service
public class ProviderService {

    private static final Logger LOG = LoggerFactory.getLogger(ProviderService.class);
    private static final String FLOW = "oauth";
    private static final Duration FLOW_LIFETIME = Duration.ofMinutes(10);
    public static final Duration LINK_LIFETIME = Duration.ofMinutes(10);

    /** A visit to a provider that has not come back yet. binding is the hash of the browser's cookie. */
    record Flow(String provider, byte[] binding, String nonce, String verifier, String link, String next,
            boolean remember, UUID userId, UUID sessionId) {
    }

    /** A browser about to be sent to a provider. binding goes in a cookie: only the browser that left may come back. */
    public record Departure(String url, String binding, boolean formPost) {
    }

    /** What a browser brings back. firstName and lastName are sent by Apple beside the token, the first time only. */
    public record Return(String state, String code, String error, String binding, String firstName, String lastName) {
    }

    /** Where a visit has led; problem is a word the screens turn into a sentence. */
    public record Arrival(AuthResult result, String next, String problem) {

        static Arrival failed(String next, String problem) {
            return new Arrival(null, next, problem);
        }
    }

    private final IdentityProviders providers;
    private final FeatureFlags features;
    private final AuthLimits limits;
    private final PendingStore pending;
    private final Identities identities;
    private final UserService users;
    private final PlatformSettings platform;
    private final SignIns signIns;
    private final RegistrationService registrations;
    private final SessionService sessions;
    private final Reauth reauth;
    private final TransactionTemplate transaction;
    private final String origin;

    ProviderService(IdentityProviders providers, FeatureFlags features, AuthLimits limits, PendingStore pending,
            Identities identities, UserService users, PlatformSettings platform, SignIns signIns,
            RegistrationService registrations, SessionService sessions, Reauth reauth,
            TransactionTemplate transaction, Settings settings) {
        this.sessions = sessions;
        this.reauth = reauth;
        this.providers = providers;
        this.features = features;
        this.limits = limits;
        this.pending = pending;
        this.identities = identities;
        this.users = users;
        this.platform = platform;
        this.signIns = signIns;
        this.registrations = registrations;
        this.transaction = transaction;
        this.origin = settings.appOrigin();
    }

    /** The providers people may use now: those configured, unless that way is switched off. */
    public List<String> offered() {
        return features.enabled(FeatureFlags.SOCIAL_SIGN_IN) ? providers.keys() : List.of();
    }

    private IdentityProvider provider(String key) {
        return providers.find(key).orElseThrow(ApiException::notFound);
    }

    private String redirect(String provider) {
        return origin + "/api/v1/auth/oauth/" + provider + "/callback";
    }

    /** Only an address within the application. */
    public static String safeNext(String next) {
        if (next == null || next.length() > 512 || !next.startsWith("/") || next.startsWith("//")
                || next.chars().anyMatch(c -> c == '\\' || c < 0x20 || c == 0x7f)) {
            return "/";
        }
        return next;
    }

    public Departure start(String key, String next, boolean remember, String link) {
        return depart(key, next, remember, link, null);
    }

    /** Sends a signed-in person to a provider, to connect it to their account. */
    public Departure connect(String key, String next, String currentPassword) {
        return depart(key, next, false, null, currentPassword == null ? "" : currentPassword);
    }

    /** {@code password} is null for signing in; for connecting it is what proves who asks. */
    private Departure depart(String key, String next, boolean remember, String link, String password) {
        var provider = provider(key);
        features.require(FeatureFlags.SOCIAL_SIGN_IN);
        // Each visit is remembered for a while, so their number is bounded too.
        limits.hit(AuthLimits.DEPARTURES, AuthLimits.caller());
        var nonce = Tokens.next();
        var binding = Tokens.next();
        var verifier = Tokens.next();
        // Another way to sign in is as good as a password to whoever adds it.
        var caller = password == null ? null : reauth.proven(password);
        // The state sent to the provider is the random token under which the visit is kept.
        var state = pending.put(FLOW, new Flow(key, Tokens.hash(binding), nonce, verifier, link, safeNext(next),
                remember, caller == null ? null : caller.account().id(),
                caller == null ? null : caller.principal().sessionId()), FLOW_LIFETIME);
        var url = provider.authorizationUrl(
                new IdentityProvider.Departure(state, nonce, verifier, redirect(key))).toString();
        return new Departure(url, binding, provider.formPost());
    }

    /**
     * Checks what came back and signs in, or leads on. An address a provider reports never connects it to an account by
     * itself: the person proves the account is theirs by signing in to it.
     */
    public Arrival finish(String key, Return back) {
        var provider = provider(key);
        // Taken, so that an answer is accepted once.
        var found = pending.take(FLOW, back.state(), Flow.class);
        if (found.isEmpty() || !found.get().provider().equals(key)
                || !MessageDigest.isEqual(found.get().binding(), Tokens.hash(back.binding()))) {
            return Arrival.failed("", "expired");
        }
        var flow = found.get();
        if (!features.enabled(FeatureFlags.SOCIAL_SIGN_IN)) {
            return Arrival.failed(flow.next(), "switched_off");
        }
        if (!back.error().isEmpty() || back.code().isEmpty()) {
            var cancelled = back.error().equals("access_denied") || back.error().equals("user_cancelled_authorize");
            return Arrival.failed(flow.next(), cancelled ? "cancelled" : "failed");
        }
        ExternalIdentity external;
        try {
            external = provider.exchange(new IdentityProvider.Answer(back.code(), flow.nonce(), flow.verifier(),
                    redirect(key)));
        } catch (IdentityProvider.Refused e) {
            LOG.warn("sign-in with {} refused: {}", key, e.getMessage());
            return Arrival.failed(flow.next(), "failed");
        }
        if (external.firstName().isEmpty() && external.lastName().isEmpty()) {
            external = external.named(back.firstName(), back.lastName());
        }
        var identity = identities.find(external);
        if (flow.userId() != null) {
            return connected(flow, external, identity.map(i -> i.userId()));
        }
        if (identity.isPresent()) {
            var account = users.find(identity.get().userId());
            if (account.isEmpty()) {
                return Arrival.failed(flow.next(), "disabled");
            }
            var used = external;
            transaction.executeWithoutResult(status -> identities.used(used));
            try {
                var result = signIns.complete(account.get(), AuthMethod.valueOf(key.toUpperCase()), flow.remember(),
                        external.subject(), flow.link());
                return new Arrival(result, flow.next(), null);
            } catch (ApiException refusal) {
                return Arrival.failed(flow.next(), "disabled");
            }
        }
        if (external.email() != null && !external.email().isEmpty()) {
            var account = users.findByEmail(external.email());
            // A registration never confirmed has no owner to ask.
            if (account.isPresent() && account.get().status() != AccountStatus.PENDING) {
                var token = pending.put(SignIns.LINK, new SignIns.PendingLink(account.get().id(), external),
                        LINK_LIFETIME);
                return new Arrival(new AuthResult(Outcome.LINK_REQUIRED, null, null, token), flow.next(), null);
            }
        }
        if (!platform.allowRegistration()) {
            return Arrival.failed(flow.next(), "registration_closed");
        }
        var result = registrations.await(new RegistrationService.Waiting(AuthMethod.valueOf(key.toUpperCase()), "",
                external, flow.remember(), flow.next()));
        return new Arrival(result, flow.next(), null);
    }

    private Arrival connected(Flow flow, ExternalIdentity external, Optional<UUID> owner) {
        // The sign-in that started this must still hold.
        if (!sessions.running(flow.sessionId())) {
            return Arrival.failed(flow.next(), "expired");
        }
        var account = users.find(flow.userId()).filter(found -> found.status() == AccountStatus.ACTIVE);
        if (account.isEmpty()) {
            return Arrival.failed(flow.next(), "disabled");
        }
        if (owner.isPresent()) {
            if (!owner.get().equals(account.get().id())) {
                return Arrival.failed(flow.next(), "identity_in_use");
            }
        } else {
            try {
                transaction.executeWithoutResult(status -> identities.attach(account.get(), external));
            } catch (Identities.Taken e) {
                return Arrival.failed(flow.next(), "provider_already_linked");
            }
        }
        return new Arrival(new AuthResult(Outcome.LINKED, account.get().id(), null, null), flow.next(), null);
    }

    /** What is waiting to be connected under a token. */
    public Responses.PendingLink pendingLink(String token) {
        var waiting = pending.get(SignIns.LINK, token, SignIns.PendingLink.class).orElseThrow(
                () -> ApiException.of(ErrorCode.LINK_EXPIRED, Message.STEP_EXPIRED));
        return new Responses.PendingLink(waiting.identity().provider(),
                waiting.identity().email() == null ? "" : waiting.identity().email());
    }
}
