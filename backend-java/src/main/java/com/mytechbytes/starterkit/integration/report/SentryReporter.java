package com.mytechbytes.starterkit.integration.report;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import com.mytechbytes.starterkit.config.Settings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends faults in the background to a Sentry-compatible service. Only so much waits to be sent, and only so much is
 * sent in a minute: a fault that repeats ten thousand times says no more than one that repeats a hundred, and must not
 * slow the application or fill the service.
 */
public class SentryReporter implements ErrorReporter, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(SentryReporter.class);
    private static final int WAITING = 100;
    private static final int PER_MINUTE = 60;
    private static final Duration SEND_WITHIN = Duration.ofSeconds(10);

    private final Settings.ErrorService service;
    private final String environment;
    private final String release;
    private final JsonMapper json;
    private final Clock clock;
    private final Consumer<String> count;
    // A redirect would carry the key elsewhere.
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(SEND_WITHIN).build();
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(WAITING), Thread.ofPlatform().name("error-report").daemon().factory(),
            (task, pool) -> dropped());
    private long minute;
    private int sent;

    public SentryReporter(Settings settings, JsonMapper json, Clock clock, Consumer<String> count) {
        this.service = settings.errorService();
        this.environment = settings.environment().name().toLowerCase();
        this.release = settings.release();
        this.json = json;
        this.clock = clock;
        this.count = count;
    }

    @Override
    public void report(Fault fault) {
        if (!allowed()) {
            dropped();
            return;
        }
        var clean = fault.cleaned();
        sender.execute(() -> send(clean));
    }

    private synchronized boolean allowed() {
        var now = clock.millis() / 60_000;
        if (now != minute) {
            minute = now;
            sent = 0;
        }
        return ++sent <= PER_MINUTE;
    }

    private void dropped() {
        count.accept("dropped");
    }

    /** An envelope: a header line, then for each item a line saying what it is and a line holding it. */
    String envelope(Fault fault) {
        var id = UUID.randomUUID().toString().replace("-", "");
        var event = new LinkedHashMap<String, Object>();
        event.put("event_id", id);
        event.put("timestamp", clock.instant().toString());
        event.put("platform", "other");
        event.put("level", "error");
        event.put("environment", environment);
        if (!release.isEmpty()) {
            event.put("release", release);
        }
        event.put("tags", Map.of("source", fault.source().name().toLowerCase(), "route", fault.route(),
                "request_id", fault.requestId()));
        event.put("exception", Map.of("values", java.util.List.of(Map.of("type", fault.kind(), "value", fault.message()))));
        event.put("extra", Map.of("stack", fault.stack()));
        return json.writeValueAsString(Map.of("event_id", id)) + "\n"
                + json.writeValueAsString(Map.of("type", "event")) + "\n"
                + json.writeValueAsString(event) + "\n";
    }

    private void send(Fault fault) {
        try {
            var request = HttpRequest.newBuilder(service.endpoint()).timeout(SEND_WITHIN)
                    .header("Content-Type", "application/x-sentry-envelope")
                    .header("X-Sentry-Auth", "Sentry sentry_version=7, sentry_client=starterkit/1.0, sentry_key=" + service.key())
                    .POST(HttpRequest.BodyPublishers.ofString(envelope(fault))).build();
            var status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status >= 300) {
                LOG.warn("the error tracking service answered {}", status);
            }
            count.accept(status < 300 ? "sent" : "failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // Logged as a warning, which is not itself reported: a failure to report would report itself.
            LOG.warn("could not report a fault: {}", e.getClass().getSimpleName());
            count.accept("failed");
        }
    }

    /** Sends what waits, for a while, as the application stops. */
    @Override
    public void close() {
        sender.shutdown();
        try {
            if (!sender.awaitTermination(5, TimeUnit.SECONDS)) {
                sender.shutdownNow();
            }
        } catch (InterruptedException e) {
            sender.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
