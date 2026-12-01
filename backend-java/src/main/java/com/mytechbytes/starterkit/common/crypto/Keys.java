package com.mytechbytes.starterkit.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

import javax.crypto.KDF;
import javax.crypto.Mac;
import javax.crypto.spec.HKDFParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.stereotype.Component;

/** The keys made from the application's secret, one for each purpose, so that no key serves two. */
@Component
public class Keys {

    private final byte[] secret;
    private final byte[] identifiers;

    Keys(Settings settings) {
        this.secret = settings.secrets().authSecret();
        this.identifiers = derive("identifiers");
    }

    /** A 32 byte key for a purpose (HKDF with SHA-256). */
    public byte[] derive(String purpose) {
        try {
            var parameters = HKDFParameterSpec.ofExtract().addIKM(secret)
                    .thenExpand(("starterkit/" + purpose).getBytes(StandardCharsets.UTF_8), 32);
            return KDF.getInstance("HKDF-SHA256").deriveData(parameters);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Hashes values that are short or guessable, such as codes and email addresses: without the key the hash cannot be
     * searched for. The boundaries of the parts are kept.
     */
    public byte[] mac(String... parts) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(identifiers, "HmacSHA256"));
            for (var part : parts) {
                var bytes = part.getBytes(StandardCharsets.UTF_8);
                mac.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
                mac.update(bytes);
            }
            return mac.doFinal();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@link #mac} written out, for names of things in the cache: no address or number appears there. */
    public String subject(String... parts) {
        return HexFormat.of().formatHex(mac(parts));
    }
}
