package com.mytechbytes.starterkit.security.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntSupplier;

import com.mytechbytes.starterkit.common.crypto.Reencryption;
import com.mytechbytes.starterkit.common.crypto.Rekeying;
import com.mytechbytes.starterkit.common.retention.Prunable;
import com.mytechbytes.starterkit.security.repository.LoginHistoryRepository;
import com.mytechbytes.starterkit.security.repository.SecuritySettingsRepository;
import com.mytechbytes.starterkit.security.repository.UserSessionRepository;
import org.springframework.stereotype.Component;

/** How long sign-ins are kept, and the authenticator secrets when the key changes. */
@Component
class SecurityRecords implements Prunable, Reencryption {

    private static final Duration SESSIONS = Duration.ofDays(90);
    private static final Duration SIGN_INS = Duration.ofDays(365);

    private final UserSessionRepository sessions;
    private final LoginHistoryRepository history;
    private final SecuritySettingsRepository settings;
    private final Rekeying rekeying;

    SecurityRecords(UserSessionRepository sessions, LoginHistoryRepository history,
            SecuritySettingsRepository settings, Rekeying rekeying) {
        this.sessions = sessions;
        this.history = history;
        this.settings = settings;
        this.rekeying = rekeying;
    }

    @Override
    public Map<String, IntSupplier> expired(Instant now) {
        var out = new LinkedHashMap<String, IntSupplier>();
        // Their refresh tokens go with them.
        out.put("sessions", () -> sessions.removeExpired(now.minus(SESSIONS)));
        out.put("sign-ins", () -> history.removeOlder(now.minus(SIGN_INS)));
        return out;
    }

    @Override
    public List<Moved> reencrypt() {
        return List.of(rekeying.move("authenticator secrets",
                after -> settings.secretsAfter(after).stream().map(row -> new Rekeying.Stored((UUID) row[0],
                        (byte[]) row[1], FactorService.context((UUID) row[0]))).toList(),
                (stored, next) -> settings.replaceSecret(stored.id(), stored.value(), next)));
    }
}
