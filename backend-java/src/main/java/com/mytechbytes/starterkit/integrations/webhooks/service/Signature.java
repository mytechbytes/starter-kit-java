package com.mytechbytes.starterkit.integrations.webhooks.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** How a delivery is signed, so that a receiver knows who sent it and when. */
public final class Signature {

    /** Carries the time a delivery was signed and its signature: "t=&lt;seconds&gt;,v1=&lt;hex&gt;". */
    public static final String HEADER = "Webhook-Signature";

    private Signature() {
    }

    /**
     * Signs a body as sent at a moment: HMAC-SHA256, keyed with the whole secret as it is written, of the time in
     * seconds, a full stop and the body.
     */
    public static String of(String secret, Instant at, byte[] body) {
        var seconds = String.valueOf(at.getEpochSecond());
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((seconds + ".").getBytes(StandardCharsets.UTF_8));
            return "t=" + seconds + ",v1=" + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
