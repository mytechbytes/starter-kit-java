package com.mytechbytes.starterkit.common.crypto;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.stereotype.Component;

/**
 * Encrypts what must not be stored as it is, with AES-256-GCM. A sealed value is bound to a context and opens only with
 * the same one, so that it cannot be moved to another record. It seals under one key and opens what any of the keys
 * sealed, so that the key can be changed without losing what is stored. The form is the nonce followed by the sealed
 * bytes.
 */
@Component
public class SecretBox {

    private static final int NONCE = 12;
    private static final int TAG_BITS = 128;

    private final List<SecretKeySpec> keys = new ArrayList<>();
    private final SecureRandom random = new SecureRandom();

    SecretBox(Settings settings) {
        keys.add(new SecretKeySpec(settings.secrets().encryptionKey(), "AES"));
        settings.secrets().otherKeys().forEach(key -> keys.add(new SecretKeySpec(key, "AES")));
    }

    public byte[] seal(byte[] plain, byte[] context) {
        var nonce = new byte[NONCE];
        random.nextBytes(nonce);
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.getFirst(), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(context);
            var sealed = cipher.doFinal(plain);
            var out = Arrays.copyOf(nonce, NONCE + sealed.length);
            System.arraycopy(sealed, 0, out, NONCE, sealed.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The value sealed under the first key, if it is under another; nothing if it is under the first already. Throws
     * {@link Unreadable} for one no key opens.
     */
    public Optional<byte[]> underFirstKey(byte[] value, byte[] context) {
        if (opens(keys.getFirst(), value, context).isPresent()) {
            return Optional.empty();
        }
        return Optional.of(seal(open(value, context), context));
    }

    private static Optional<byte[]> opens(SecretKeySpec key, byte[] value, byte[] context) {
        if (value.length <= NONCE) {
            return Optional.empty();
        }
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, value, 0, NONCE));
            cipher.updateAAD(context);
            return Optional.of(cipher.doFinal(value, NONCE, value.length - NONCE));
        } catch (AEADBadTagException e) {
            return Optional.empty(); // sealed under another key, or not for this context
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Throws {@link Unreadable} for a value no key opens with this context. */
    public byte[] open(byte[] value, byte[] context) {
        for (var key : keys) {
            var opened = opens(key, value, context);
            if (opened.isPresent()) {
                return opened.get();
            }
        }
        throw new Unreadable();
    }

    public static final class Unreadable extends RuntimeException {
        Unreadable() {
            super("a stored value cannot be opened with any of the keys");
        }
    }
}
