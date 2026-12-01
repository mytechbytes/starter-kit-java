package com.mytechbytes.starterkit.auth.service;

import java.time.Duration;

import com.mytechbytes.starterkit.common.crypto.Keys;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.ratelimit.RateLimiter;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import org.springframework.stereotype.Component;

/** The limits on trying things. Each counts across every instance of the server. */
@Component
public class AuthLimits {

    static final RateLimit REGISTER = new RateLimit("register_ip", 20, Duration.ofHours(1));
    static final RateLimit LOGIN = new RateLimit("login_ip", 50, Duration.ofMinutes(15));
    static final RateLimit DEPARTURES = new RateLimit("oauth_ip", 60, Duration.ofMinutes(15));
    static final RateLimit LOCK_FROM_ONE_ADDRESS = new RateLimit("login_pair", 5, Duration.ofMinutes(15));
    /** Higher, so that a stranger cannot easily lock someone out, yet guessing from many places still stops. */
    static final RateLimit LOCK_EVERYWHERE = new RateLimit("login_account", 30, Duration.ofMinutes(15));
    static final RateLimit MAIL_REQUESTS = new RateLimit("mail_ip", 20, Duration.ofHours(1));
    static final RateLimit MAIL_TO_ADDRESS = new RateLimit("mail_address", 3, Duration.ofHours(1));
    static final RateLimit LINKS = new RateLimit("link_ip", 60, Duration.ofMinutes(15));
    static final RateLimit VERIFY_TRIES = new RateLimit("verify_password", 10, Duration.ofHours(1));
    static final RateLimit PASSKEYS = new RateLimit("passkey_ip", 60, Duration.ofMinutes(15));
    static final RateLimit REAUTH = new RateLimit("reauth", 10, Duration.ofMinutes(15));
    static final RateLimit EMAIL_CHANGES = new RateLimit("email_change", 5, Duration.ofHours(1));
    // However many numbers are named: each code costs money and reaches a stranger if the number is not one's own.
    static final RateLimit PHONE_CHANGES = new RateLimit("phone_change", 10, Duration.ofHours(24));
    static final RateLimit CHALLENGE_TRIES = new RateLimit("second_step", 5, Duration.ofMinutes(5));
    static final RateLimit FACTOR_TRIES = new RateLimit("second_step_account", 10, Duration.ofMinutes(15));
    // How much may be tried before a person is asked to show that they are one.
    static final RateLimit ASK_AFTER_FAILURES = new RateLimit("ask_failures_ip", 3, Duration.ofMinutes(15));
    static final RateLimit ASK_AFTER_ACCOUNT_FAILURES = new RateLimit("ask_failures_account", 6,
            Duration.ofMinutes(15));
    static final RateLimit ASK_AFTER_MESSAGES = new RateLimit("ask_messages_ip", 3, Duration.ofHours(1));

    private final RateLimiter limiter;
    private final Keys keys;

    AuthLimits(RateLimiter limiter, Keys keys) {
        this.limiter = limiter;
        this.keys = keys;
    }

    /** Counts a try and refuses one too many. */
    void hit(RateLimit limit, String subject) {
        limiter.hit(limit, subject);
    }

    /** Counts a try and says whether it is within the limit. */
    boolean tryHit(RateLimit limit, String subject) {
        return limiter.tryHit(limit, subject);
    }

    void reset(RateLimit limit, String subject) {
        limiter.reset(limit, subject);
    }

    /** Where the request came from, as a subject to limit. */
    static String caller() {
        return RequestInfo.current().map(RequestInfo::network).orElse("unknown");
    }

    /** Keeps addresses and numbers out of names in the cache. */
    String subject(String... parts) {
        var all = new String[parts.length + 1];
        all[0] = "limit";
        System.arraycopy(parts, 0, all, 1, parts.length);
        return keys.subject(all);
    }

    /** Counts a message to an address, and says whether one more may go. Kinds are counted apart. */
    boolean maySend(String kind, String email) {
        return limiter.tryHit(MAIL_TO_ADDRESS, subject(kind, email.toLowerCase(java.util.Locale.ROOT)));
    }
}
