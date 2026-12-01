package com.mytechbytes.starterkit.auth.service;

import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;

import com.mytechbytes.starterkit.common.crypto.Tokens;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Component;

/** Sign-ins that have passed their first step and wait for the second. */
@Component
class Challenges {

    static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final String KIND = "challenge";

    /** A sign-in under way. link names a provider waiting to be connected. */
    record Attempt(UUID userId, AuthMethod method, boolean remember, String identifier, String link) {
    }

    private final PendingStore pending;
    private final UserService users;
    private final AuthLimits limits;

    Challenges(PendingStore pending, UserService users, AuthLimits limits) {
        this.pending = pending;
        this.users = users;
        this.limits = limits;
    }

    static ApiException spent() {
        return ApiException.of(ErrorCode.LINK_EXPIRED, Message.SECOND_STEP_EXPIRED);
    }

    String keep(Attempt attempt) {
        return pending.put(KIND, attempt, LIFETIME);
    }

    Attempt waiting(String token) {
        return pending.get(KIND, token, Attempt.class).orElseThrow(Challenges::spent);
    }

    Account account(Attempt attempt) {
        return users.find(attempt.userId()).orElseThrow(Challenges::spent);
    }

    /** Taken, so that one first step opens one session. */
    Attempt take(String token) {
        var taken = pending.take(KIND, token, Attempt.class).orElseThrow(Challenges::spent);
        limits.reset(AuthLimits.FACTOR_TRIES, taken.userId().toString());
        return taken;
    }

    /** One sign-in gets a few tries, then starts again from the first step. */
    void countTry(String token) {
        if (!limits.tryHit(AuthLimits.CHALLENGE_TRIES, HexFormat.of().formatHex(Tokens.hash(token)))) {
            pending.take(KIND, token, Attempt.class);
            throw spent();
        }
    }
}
