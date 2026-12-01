package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Someone who has joined and confirmed their address, with a browser signed in. */
record Person(Browser browser, String email, UUID id) {

    static final String PASSWORD = "a first long password";

    /** The code an authenticator app would show, this many periods from now. */
    static String code(String base32, int periods) {
        var bits = 0;
        var buffer = 0;
        var secret = new java.io.ByteArrayOutputStream();
        for (var c : base32.toCharArray()) {
            buffer = (buffer << 5) | "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                secret.write((buffer >> bits) & 0xff);
            }
        }
        try {
            var mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret.toByteArray(), "HmacSHA1"));
            var step = System.currentTimeMillis() / 30_000 + periods;
            var hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            var number = ByteBuffer.wrap(hash, hash[19] & 0x0f, 4).getInt() & 0x7fffffff;
            return String.format("%06d", number % 1_000_000);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static Person join(IntegrationTest test, String firstName) {
        var email = firstName.toLowerCase() + "-" + UUID.randomUUID() + "@example.com";
        var browser = new Browser(test.port, IntegrationTest.ORIGIN);
        var joined = browser.post("/auth/register", test.json.writeValueAsString(Map.of("firstName", firstName,
                "lastName", "Park", "email", email, "password", PASSWORD, "acceptTerms", true)));
        assertThat(joined.statusCode()).as(joined.body()).isEqualTo(200);
        var token = test.mailbox.find(test.dispatcher, email, "#token=([A-Za-z0-9_-]+)");
        var verified = browser.post("/auth/email/verify",
                test.json.writeValueAsString(Map.of("token", token, "password", PASSWORD)));
        assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
        var id = test.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
        return new Person(browser, email, id);
    }
}
