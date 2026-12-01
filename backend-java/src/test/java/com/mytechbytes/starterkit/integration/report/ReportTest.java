package com.mytechbytes.starterkit.integration.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.mytechbytes.starterkit.config.Settings;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ReportTest {

    @Test
    void removesWhatLooksLikeAnAddressANumberOrASecret() {
        for (var found : Map.of(
                "postgres://app:hunter2@db/x", "hunter2",
                "GET https://app.example.com/reset?token=abc123def", "abc123def",
                "Authorization: Bearer abcdefgh12345678", "abcdefgh12345678",
                "password=hunter2", "hunter2",
                "no such user sam@example.com", "sam@example.com",
                "bad jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2lnbmF0dXJlaGVyZQ", "c2lnbmF0",
                "key sk_0123456789012345678901234567890123456789 refused", "sk_0123456789",
                "sms to +91 98765 43210 failed", "98765").entrySet()) {
            assertThat(Scrubber.scrub(found.getKey())).as(found.getKey()).doesNotContain(found.getValue());
        }
        assertThat(Scrubber.scrub("TypeError: x is undefined at /teams")).isEqualTo("TypeError: x is undefined at /teams");
    }

    @Test
    void cutsWhatIsTooLong() {
        var fault = new Fault(Fault.Source.SERVER, "k", "word ".repeat(1000), null, "/", "id").cleaned();
        assertThat(fault.message()).hasSize(2001).endsWith("…");
        assertThat(fault.stack()).isEmpty();
    }

    @Test
    void sendsACleanFaultToTheService() throws Exception {
        var received = new LinkedBlockingQueue<String[]>();
        var service = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        service.createContext("/api/7/envelope/", exchange -> {
            received.add(new String[] {exchange.getRequestHeaders().getFirst("X-Sentry-Auth"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)});
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        service.start();
        var settings = Settings.load(Map.ofEntries(
                Map.entry("APP_ENV", "test"),
                Map.entry("APP_ORIGIN", "http://localhost"),
                Map.entry("DATABASE_URL", "postgres://u:p@db/x"),
                Map.entry("REDIS_URL", "redis://cache"),
                Map.entry("APP_VERSION", "1.2.3"),
                Map.entry("SMTP_HOST", "mail"),
                Map.entry("MAIL_FROM", "a@example.com"),
                Map.entry("AUTH_SECRET", "test-secret-of-at-least-thirty-two-characters"),
                Map.entry("ENCRYPTION_KEY", "00".repeat(32)),
                Map.entry("ERROR_REPORTING_DSN", "http://the-key@127.0.0.1:" + service.getAddress().getPort() + "/7"))::get);
        var outcomes = new LinkedBlockingQueue<String>();
        try (var reporter = new SentryReporter(settings, JsonMapper.builder().build(), Clock.systemUTC(), outcomes::add)) {
            reporter.report(new Fault(Fault.Source.SERVER, "Boom", "for sam@example.com", "at x", "/teams/{teamId}", "r-1"));

            var sent = received.poll(10, TimeUnit.SECONDS);
            assertThat(sent).isNotNull();
            assertThat(sent[0]).contains("sentry_key=the-key");
            assertThat(sent[1]).contains("\"Boom\"", "/teams/{teamId}", "1.2.3", "[email]").doesNotContain("sam@example.com");
            assertThat(sent[1].lines()).hasSize(3);
            assertThat(outcomes.poll(10, TimeUnit.SECONDS)).isEqualTo("sent");
        } finally {
            service.stop(0);
        }
    }
}
