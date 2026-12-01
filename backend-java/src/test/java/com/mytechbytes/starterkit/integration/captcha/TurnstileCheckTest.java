package com.mytechbytes.starterkit.integration.captcha;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import com.mytechbytes.starterkit.config.Settings;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TurnstileCheckTest {

    @Test
    void believesOnlyAConfirmedAnswerMadeForTheForm() throws IOException {
        var sent = new ArrayList<String>();
        var answers = new LinkedList<>(List.of(
                "{\"success\":true,\"action\":\"register\"}",
                "{\"success\":true,\"action\":\"sign_in\"}",
                "{\"success\":false,\"error-codes\":[\"timeout-or-duplicate\"]}",
                "{\"success\":false,\"error-codes\":[\"invalid-input-secret\"]}"));
        var service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        service.createContext("/", exchange -> {
            sent.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            var body = answers.removeFirst().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        service.start();
        try {
            var check = new TurnstileCheck(new Settings.Turnstile("site", "the secret",
                    "http://127.0.0.1:" + service.getAddress().getPort() + "/verify"),
                    JsonMapper.builder().build());
            assertThat(check.siteKey()).hasValue("site");
            assertThatCode(() -> check.verify("an answer", "register", "203.0.113.5")).doesNotThrowAnyException();
            assertThat(sent.getFirst()).isEqualTo("secret=the+secret&response=an+answer&remoteip=203.0.113.5");
            assertThatThrownBy(() -> check.verify("an answer", "register", null))
                    .isInstanceOf(HumanCheck.Failed.class);
            assertThatThrownBy(() -> check.verify("used", "register", null)).isInstanceOf(HumanCheck.Failed.class);
            // A wrong secret is put right by whoever runs the application, not by the person.
            assertThatThrownBy(() -> check.verify("an answer", "register", null)).isInstanceOf(IOException.class);
            assertThatThrownBy(() -> check.verify("x".repeat(3000), "register", null))
                    .isInstanceOf(HumanCheck.Failed.class);
            assertThat(sent).hasSize(4);
        } finally {
            service.stop(0);
        }
    }
}
