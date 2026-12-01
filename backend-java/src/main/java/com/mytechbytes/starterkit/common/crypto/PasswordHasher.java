package com.mytechbytes.starterkit.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.springframework.stereotype.Component;

/**
 * Argon2id password hashes in the standard {@code $argon2id$} form. Each hash records its cost, so that the cost can be
 * raised without invalidating stored passwords. Hashing takes 64 MiB, so only a few run at once: a burst of sign-ins
 * must not exhaust memory.
 */
@Component
public class PasswordHasher {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;

    private static final int MEMORY_KIB = 64 * 1024;
    private static final int ITERATIONS = 3;
    private static final int THREADS = 2;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BYTES = 32;
    private static final Pattern FORM = Pattern.compile(
            "\\$argon2id\\$v=19\\$m=(\\d{1,7}),t=(\\d{1,3}),p=(\\d{1,3})\\$([A-Za-z0-9+/]+)\\$([A-Za-z0-9+/]+)");

    private final Semaphore slots = new Semaphore(Math.max(2, Runtime.getRuntime().availableProcessors() / THREADS));
    private final SecureRandom random = new SecureRandom();
    // A hash of nothing anyone knows, to spend the same time on an account that does not exist.
    private volatile String decoy;

    public static boolean acceptable(String password) {
        if (password == null) {
            return false;
        }
        var length = password.codePointCount(0, password.length());
        return length >= MIN_LENGTH && length <= MAX_LENGTH;
    }

    public String hash(String password) {
        var salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        var key = derive(password, salt, ITERATIONS, MEMORY_KIB, THREADS, KEY_BYTES);
        var base64 = Base64.getEncoder().withoutPadding();
        return "$argon2id$v=19$m=" + MEMORY_KIB + ",t=" + ITERATIONS + ",p=" + THREADS + "$" + base64.encodeToString(salt)
                + "$" + base64.encodeToString(key);
    }

    /**
     * Whether the password made the hash. With no hash it answers no, after as long as with one, so that timing does not
     * tell which accounts exist.
     */
    public boolean matches(String password, String hash) {
        var missing = hash == null;
        if (missing) {
            if (decoy == null) {
                decoy = hash(UUID.randomUUID().toString());
            }
            hash = decoy;
        }
        // Nothing longer is ever accepted, and hashing it would be wasted work.
        if (password.length() > 4 * MAX_LENGTH) {
            password = "";
        }
        var form = FORM.matcher(hash);
        if (!form.matches()) {
            throw new IllegalStateException("a stored password hash is malformed");
        }
        var memory = Integer.parseInt(form.group(1));
        var iterations = Integer.parseInt(form.group(2));
        var threads = Integer.parseInt(form.group(3));
        var salt = Base64.getDecoder().decode(form.group(4));
        var want = Base64.getDecoder().decode(form.group(5));
        if (iterations == 0 || threads == 0 || memory > 1 << 20 || want.length < 16 || want.length > 64) {
            throw new IllegalStateException("a stored password hash is malformed");
        }
        var got = derive(password, salt, iterations, memory, threads, want.length);
        return MessageDigest.isEqual(got, want) && !missing;
    }

    private byte[] derive(String password, byte[] salt, int iterations, int memory, int threads, int length) {
        slots.acquireUninterruptibly();
        try {
            var generator = new Argon2BytesGenerator();
            generator.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(salt).withIterations(iterations).withMemoryAsKB(memory).withParallelism(threads).build());
            var out = new byte[length];
            generator.generateBytes(password.getBytes(StandardCharsets.UTF_8), out);
            return out;
        } finally {
            slots.release();
        }
    }
}
