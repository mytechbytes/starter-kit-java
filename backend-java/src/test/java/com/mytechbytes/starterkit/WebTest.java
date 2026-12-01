package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.push.PushMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.ApplicationContext;

class WebTest extends IntegrationTest {

    private static final String FAULT = "{\"kind\":\"TypeError\",\"message\":\"x is undefined\",\"page\":\"/teams\"}";

    @LocalManagementPort
    int metricsPort;

    @Autowired
    ApplicationContext context;

    private HttpResponse<String> report(String from, String body, String... more) throws Exception {
        var headers = new java.util.ArrayList<>(java.util.List.of(
                "X-Requested-With", "test", "Origin", ORIGIN, "X-Forwarded-For", from));
        headers.addAll(java.util.List.of(more));
        if (!headers.contains("Content-Type")) {
            headers.addAll(java.util.List.of("Content-Type", "application/json"));
        }
        return send("POST", "/api/v1/errors", body, headers.toArray(String[]::new));
    }

    @Test
    void saysItRunsAndCanServe() throws Exception {
        assertThat(get("/healthz").body()).isEqualTo("{\"status\":\"ok\"}");
        var ready = get("/readyz");
        assertThat(ready.statusCode()).isEqualTo(200);
        assertThat(body(ready).path("status").asString()).isEqualTo("ok");
        for (var check : new String[] {"database", "schema", "cache"}) {
            assertThat(body(ready).path("checks").path(check).asString()).as(check).isEqualTo("ok");
        }
    }

    @Test
    void servesItsDescription() throws Exception {
        var document = get("/api/v1/openapi.yaml");
        assertThat(document.statusCode()).isEqualTo(200);
        assertThat(document.headers().firstValue("Content-Type").orElseThrow().replace(" ", "").toLowerCase())
                .isEqualTo("application/yaml;charset=utf-8");
        assertThat(document.body()).startsWith("openapi: 3.1.0");
    }

    @Test
    void everyAnswerIsGuarded() throws Exception {
        for (var path : new String[] {"/healthz", "/nowhere"}) {
            var headers = get(path).headers();
            assertThat(headers.firstValue("Content-Security-Policy")).hasValue("default-src 'none'; frame-ancestors 'none'");
            assertThat(headers.firstValue("X-Content-Type-Options")).hasValue("nosniff");
            assertThat(headers.firstValue("X-Frame-Options")).hasValue("DENY");
            assertThat(headers.firstValue("Referrer-Policy")).hasValue("no-referrer");
            assertThat(headers.firstValue("Cross-Origin-Resource-Policy")).hasValue("same-origin");
            assertThat(headers.allValues("Cache-Control")).containsExactly("no-store");
            assertThat(headers.firstValue("X-Request-ID")).isPresent();
            assertThat(headers.firstValue("Set-Cookie")).isEmpty();
            assertThat(headers.firstValue("WWW-Authenticate")).isEmpty();
            // Only said over https, which production insists on.
            assertThat(headers.firstValue("Strict-Transport-Security")).isEmpty();
        }
    }

    @Test
    void refusalsHaveOneShapeAndTheCallersLanguage() throws Exception {
        var missing = get("/api/v1/nowhere");
        assertThat(missing.statusCode()).isEqualTo(404);
        assertThat(missing.body())
                .isEqualTo("{\"error\":{\"code\":\"not_found\",\"message\":\"There is nothing at this address.\"}}");
        assertThat(body(get("/nowhere", "Accept-Language", "hi-IN,en;q=0.8")).path("error").path("message").asString())
                .isEqualTo("इस पते पर कुछ नहीं है।");

        var wrongMethod = get("/api/v1/errors");
        assertThat(wrongMethod.statusCode()).isEqualTo(405);
        assertThat(errorCode(wrongMethod)).isEqualTo("method_not_allowed");
    }

    @Test
    void refusesChangesStartedByAnotherSite() throws Exception {
        var json = "application/json";
        // Without the header another site cannot add.
        var bare = send("POST", "/api/v1/errors", FAULT, "Content-Type", json, "Origin", ORIGIN);
        assertThat(bare.statusCode()).isEqualTo(403);
        assertThat(errorCode(bare)).isEqualTo("cross_origin_refused");
        // From another origin, or said by the browser to be from another site.
        var foreign = send("POST", "/api/v1/errors", FAULT, "Content-Type", json, "X-Requested-With", "test",
                "Origin", "https://elsewhere.example");
        assertThat(errorCode(foreign)).isEqualTo("cross_origin_refused");
        var crossSite = send("POST", "/api/v1/errors", FAULT, "Content-Type", json, "X-Requested-With", "test",
                "Sec-Fetch-Site", "cross-site");
        assertThat(errorCode(crossSite)).isEqualTo("cross_origin_refused");
        // The browser's word that it is the same origin is taken.
        var own = send("POST", "/api/v1/errors", FAULT, "Content-Type", json, "X-Requested-With", "test",
                "Sec-Fetch-Site", "same-origin", "X-Forwarded-For", "198.51.100.1");
        assertThat(own.statusCode()).isEqualTo(204);
    }

    @Test
    void takesAReportOfAFault() throws Exception {
        assertThat(report("198.51.100.2", FAULT).statusCode()).isEqualTo(204);

        var empty = report("198.51.100.2", "{\"message\":\" \",\"page\":\"teams\",\"kind\":\"" + "k".repeat(101) + "\"}");
        assertThat(empty.statusCode()).isEqualTo(422);
        var fields = body(empty).path("error").path("fields");
        assertThat(fields.path("message").asString()).isEqualTo("Say what went wrong.");
        assertThat(fields.path("page").asString()).isEqualTo("Give the path of the page.");
        assertThat(fields.path("kind").asString()).isEqualTo("This is too long.");

        for (var unreadable : new String[] {"{", "{\"message\":\"x\",\"more\":1}", "{\"message\":5}",
                "{\"message\":\"x\"} {}", ""}) {
            var answer = report("198.51.100.2", unreadable);
            assertThat(answer.statusCode()).as(unreadable).isEqualTo(400);
            assertThat(errorCode(answer)).isEqualTo("bad_request");
        }

        var plain = report("198.51.100.2", FAULT, "Content-Type", "text/plain");
        assertThat(plain.statusCode()).isEqualTo(415);

        var large = report("198.51.100.2", "{\"message\":\"" + "x".repeat(17 * 1024) + "\"}");
        assertThat(large.statusCode()).isEqualTo(413);
    }

    @Test
    void limitsHowOftenACallerReports() throws Exception {
        for (var i = 0; i < 20; i++) {
            assertThat(report("203.0.113.5", FAULT).statusCode()).isEqualTo(204);
        }
        var refused = report("203.0.113.5", FAULT, "Accept-Language", "hi");
        assertThat(refused.statusCode()).isEqualTo(429);
        assertThat(errorCode(refused)).isEqualTo("rate_limited");
        assertThat(Integer.parseInt(refused.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 600);
        assertThat(body(refused).path("error").path("message").asString()).contains("मिनट");
        // Rubbish counts too, and someone else is not held back.
        assertThat(report("203.0.113.5", "{").statusCode()).isEqualTo(429);
        assertThat(report("203.0.113.6", FAULT).statusCode()).isEqualTo(204);
        // A caller cannot pass for another by adding to the header: the proxy's own addition is what counts.
        assertThat(report("192.0.2.99, 203.0.113.5", FAULT).statusCode()).isEqualTo(429);
    }

    @Test
    void sendsMeasurementsNowhereByItself() {
        assertThat(context.getBeansOfType(MeterRegistry.class).values())
                .noneMatch(registry -> registry instanceof PushMeterRegistry);
    }

    @Test
    void measuresOnAPortOfItsOwn() throws Exception {
        report("198.51.100.3", FAULT);
        get("/nobody/typed-this");
        try (var client = HttpClient.newHttpClient()) {
            var metrics = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + metricsPort + "/metrics")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(metrics.statusCode()).isEqualTo(200);
            assertThat(metrics.body()).contains("starterkit_faults_total{source=\"browser\"}")
                    // Under the names the shared alerts and browser tests know, with no address as it was typed.
                    .contains("starterkit_http_requests_total{method=\"POST\",route=\"/api/v1/errors\"")
                    .contains("starterkit_http_requests_total{method=\"GET\",route=\"unmatched\",status=\"404\"}")
                    .contains("starterkit_http_request_duration_seconds_bucket{method=\"POST\"")
                    .doesNotContain("typed-this");
        }
        assertThat(get("/metrics").statusCode()).isEqualTo(404);
        assertThat(get("/env").statusCode()).isEqualTo(404);
    }
}
