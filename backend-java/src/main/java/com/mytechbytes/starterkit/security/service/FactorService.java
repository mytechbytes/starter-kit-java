package com.mytechbytes.starterkit.security.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.crypto.Keys;
import com.mytechbytes.starterkit.common.crypto.SecretBox;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.security.entity.RecoveryCode;
import com.mytechbytes.starterkit.security.entity.SecuritySettings;
import com.mytechbytes.starterkit.security.repository.RecoveryCodeRepository;
import com.mytechbytes.starterkit.security.repository.SecuritySettingsRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The second step of signing in: a code from an authenticator app, with one-time recovery codes for when the app is not
 * to hand. It asks nobody whether they may: callers establish that.
 */
@Service
public class FactorService {

    private static final int RECOVERY_CODES = 10;
    private static final Duration SETUP_LIFETIME = Duration.ofMinutes(10);
    /** No 0, o, 1, l or i, which are read wrongly. */
    private static final String LETTERS = "abcdefghjkmnpqrstuvwxyz23456789";

    /** Whether the second step is on. */
    public record Status(boolean enabled, Instant enabledAt, long recoveryCodesLeft) {
    }

    /** What an authenticator app is set up with: the secret to type in, the address and that as a picture. */
    public record Enrollment(String secret, String url, String qr) {
    }

    private final SecuritySettingsRepository settings;
    private final RecoveryCodeRepository codes;
    private final StringRedisTemplate redis;
    private final SecretBox box;
    private final Keys keys;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    FactorService(SecuritySettingsRepository settings, RecoveryCodeRepository codes, StringRedisTemplate redis,
            SecretBox box, Keys keys, AuditRecorder audit, TransactionTemplate transaction, Clock clock) {
        this.settings = settings;
        this.codes = codes;
        this.redis = redis;
        this.box = box;
        this.keys = keys;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    static byte[] context(UUID userId) {
        return ("totp:" + userId).getBytes(StandardCharsets.UTF_8);
    }

    private static String setupKey(UUID userId) {
        return "totp:setup:" + userId;
    }

    public Status status(UUID userId) {
        return settings.findById(userId)
                .map(stored -> new Status(true, stored.enabledAt(), codes.left(userId)))
                .orElse(new Status(false, null, 0));
    }

    /** A colon would split the label the app shows. */
    private static String label(String text) {
        return URLEncoder.encode(text.replace(':', ' '), StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Makes a new secret. Nothing is switched on until {@link #enable} shows the app has it. */
    public Enrollment setUp(UUID userId, String issuer, String account) {
        if (settings.findById(userId).isPresent()) {
            throw new FactorException(FactorException.Reason.ON_ALREADY);
        }
        var secret = new byte[20];
        random.nextBytes(secret);
        redis.opsForValue().set(setupKey(userId),
                Base64.getEncoder().encodeToString(box.seal(secret, context(userId))), SETUP_LIFETIME);
        var text = Totp.base32(secret);
        var url = "otpauth://totp/" + label(issuer) + ":" + label(account) + "?algorithm=SHA1&digits=6&issuer="
                + label(issuer) + "&period=" + Totp.PERIOD + "&secret=" + text;
        return new Enrollment(text, url, QrCode.of(url, 220));
    }

    /** Removes what people add when typing a code. */
    private static String tidy(String code) {
        return code == null ? "" : code.strip().replace(" ", "").replace("-", "").toLowerCase(Locale.ROOT);
    }

    private byte[] hash(UUID userId, String code) {
        return keys.mac("recovery", userId.toString(), tidy(code));
    }

    /** A new set of recovery codes. Only their hashes are kept: they are shown now and never again. */
    private List<String> replaceCodes(UUID userId) {
        codes.removeAll(userId);
        var made = new ArrayList<String>();
        while (made.size() < RECOVERY_CODES) {
            var code = new StringBuilder();
            for (var i = 0; i < 10; i++) {
                code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
            }
            code.insert(5, '-');
            made.add(code.toString());
            codes.save(new RecoveryCode(Ids.next(), userId, hash(userId, code.toString()), clock.instant()));
        }
        return made;
    }

    private void record(String action, UUID userId) {
        audit.record(AuditEntry.of(AuditEntry.Category.SECURITY, action, "user", userId));
    }

    /** Switches the second step on once a code shows the app was set up, and returns the recovery codes. */
    public List<String> enable(UUID userId, String code) {
        var held = redis.opsForValue().get(setupKey(userId));
        if (held == null) {
            throw new FactorException(FactorException.Reason.SETUP_EXPIRED);
        }
        var sealed = Base64.getDecoder().decode(held);
        byte[] secret;
        try {
            secret = box.open(sealed, context(userId));
        } catch (SecretBox.Unreadable e) {
            throw new FactorException(FactorException.Reason.SETUP_EXPIRED);
        }
        var step = Totp.matching(secret, tidy(code), clock.instant());
        if (step.isEmpty()) {
            throw new FactorException(FactorException.Reason.WRONG_CODE);
        }
        var made = transaction.execute(status -> {
            if (settings.findById(userId).isPresent()) {
                throw new FactorException(FactorException.Reason.ON_ALREADY);
            }
            try {
                settings.saveAndFlush(new SecuritySettings(userId, sealed, clock.instant(), step.getAsLong()));
            } catch (DataIntegrityViolationException e) {
                throw new FactorException(FactorException.Reason.ON_ALREADY);
            }
            var list = replaceCodes(userId);
            record("mfa.enabled", userId);
            return list;
        });
        redis.delete(setupKey(userId));
        return made;
    }

    /** Accepts a code from the app, or a recovery code. Each works once. */
    public void verify(UUID userId, String given) {
        var stored = settings.findById(userId)
                .orElseThrow(() -> new FactorException(FactorException.Reason.NOT_ON));
        var code = tidy(given);
        if (code.length() == 6) {
            var step = Totp.matching(box.open(stored.secret(), context(userId)), code, clock.instant());
            if (step.isEmpty()
                    || transaction.execute(status -> settings.claimStep(userId, step.getAsLong())) == 0) {
                throw new FactorException(FactorException.Reason.WRONG_CODE);
            }
            return;
        }
        if (code.length() == 10) {
            transaction.executeWithoutResult(status -> {
                if (codes.use(userId, hash(userId, code), clock.instant()) == 0) {
                    throw new FactorException(FactorException.Reason.WRONG_CODE);
                }
                record("mfa.recovery_used", userId);
            });
            return;
        }
        throw new FactorException(FactorException.Reason.WRONG_CODE);
    }

    /** Switches the second step off. */
    public void disable(UUID userId) {
        transaction.executeWithoutResult(status -> {
            codes.removeAll(userId);
            if (settings.remove(userId) > 0) {
                record("mfa.disabled", userId);
            }
        });
    }

    /** Replaces the recovery codes. */
    public List<String> newRecoveryCodes(UUID userId) {
        return transaction.execute(status -> {
            if (settings.findById(userId).isEmpty()) {
                throw new FactorException(FactorException.Reason.NOT_ON);
            }
            var made = replaceCodes(userId);
            record("mfa.recovery_codes", userId);
            return made;
        });
    }
}
