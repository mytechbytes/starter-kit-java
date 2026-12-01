package com.mytechbytes.starterkit.security.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class TotpTest {

    private static final byte[] SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    /** The test values of RFC 6238, appendix B, cut to the six digits apps show. */
    @Test
    void makesTheCodesOfTheStandard() {
        assertThat(Totp.code(SECRET, 59 / 30)).isEqualTo("287082");
        assertThat(Totp.code(SECRET, 1111111109L / 30)).isEqualTo("081804");
        assertThat(Totp.code(SECRET, 20000000000L / 30)).isEqualTo("353130");
        assertThat(Totp.base32(SECRET)).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
    }

    @Test
    void allowsAClockOneStepOut() {
        var now = Instant.ofEpochSecond(1111111109L);
        var step = now.getEpochSecond() / 30;
        for (var offset : new long[] {-1, 0, 1}) {
            assertThat(Totp.matching(SECRET, Totp.code(SECRET, step + offset), now)).hasValue(step + offset);
        }
        assertThat(Totp.matching(SECRET, Totp.code(SECRET, step + 2), now)).isEmpty();
        assertThat(Totp.matching(SECRET, "", now)).isEmpty();
    }
}
