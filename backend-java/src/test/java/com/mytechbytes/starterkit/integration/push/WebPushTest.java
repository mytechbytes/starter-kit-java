package com.mytechbytes.starterkit.integration.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.interfaces.ECPublicKey;

import com.mytechbytes.starterkit.integration.outbound.OutboundGuard;
import org.junit.jupiter.api.Test;

class WebPushTest {

    /** The worked example of RFC 8291, appendix A: the same keys and salt give the same bytes. */
    @Test
    void encryptsAsTheStandardShows() throws Exception {
        var from = PushKeys.parse("yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw");
        ECPublicKey to = PushKeys.publicKey(PushKeys.decode(
                "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4"));
        var sealed = WebPushSender.seal(
                "When I grow up, I want to be a watermelon".getBytes(StandardCharsets.US_ASCII), to,
                PushKeys.decode("BTBZMqHH6r4Tts7J_aSIgg"), from.privateKey(), from.publicPoint(),
                PushKeys.decode("DGv6ra1nlYgDCS1FRnbzlw"));
        assertThat(PushKeys.TEXT.encodeToString(sealed)).isEqualTo(
                "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEq"
                        + "KK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN");
    }

    @Test
    void readsOnlyUsableKeys() throws Exception {
        var made = PushKeys.make();
        assertThat(PushKeys.parse(made).publicPoint()).hasSize(65).startsWith(4);
        for (var bad : new String[] {"", "short", "!!!", "A".repeat(43)}) {
            assertThatThrownBy(() -> PushKeys.parse(bad)).isInstanceOf(java.security.GeneralSecurityException.class);
        }
        var offCurve = new byte[65];
        offCurve[0] = 4;
        offCurve[64] = 1;
        assertThatThrownBy(() -> PushKeys.publicKey(offCurve))
                .isInstanceOf(java.security.GeneralSecurityException.class);
    }

    @Test
    void callsNothingInAPrivateNetwork() throws Exception {
        var guard = new OutboundGuard(false);
        assertThat(guard.check("https://push.example.com/send/abc")).hasHost("push.example.com");
        for (var address : new String[] {"http://push.example.com/", "https://localhost/", "https://a.localhost/",
                "https://127.0.0.1/", "https://10.0.0.5/", "https://192.168.1.1/", "https://169.254.169.254/latest",
                "https://100.64.0.1/", "https://0.0.0.0/", "https://[::1]/", "https://[fd00::1]/",
                "https://user@push.example.com/", "https://push.example.com/#x", "ftp://push.example.com/",
                " https://push.example.com/", "https://" + "a".repeat(1000) + ".example.com/"}) {
            assertThatThrownBy(() -> guard.check(address)).as(address).isInstanceOf(OutboundGuard.Refused.class);
        }
        assertThat(new OutboundGuard(true).check("http://127.0.0.1:9/x")).hasPort(9);
    }
}
