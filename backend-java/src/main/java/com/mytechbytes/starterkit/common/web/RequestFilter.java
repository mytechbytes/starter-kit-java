package com.mytechbytes.starterkit.common.web;

import java.io.IOException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import com.mytechbytes.starterkit.config.Settings;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Gives each request an id of our own choosing, finds the caller's address, and writes one line about it. Queries and
 * bodies are left out, as they can carry secrets.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger("request");

    // A method is whatever a caller writes: anything unusual is counted as one thing.
    private static final Set<String> METHODS =
            Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

    private static final Duration[] BUCKETS = Stream.of(5, 10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10000)
            .map(Duration::ofMillis).toArray(Duration[]::new);

    private final Settings settings;
    private final MeterRegistry meters;

    RequestFilter(Settings settings, MeterRegistry meters) {
        this.settings = settings;
        this.meters = meters;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var userAgent = request.getHeader("User-Agent");
        if (userAgent != null && userAgent.length() > 512) {
            userAgent = userAgent.substring(0, 512);
        }
        var accepts = request.getHeader("Accept-Language");
        if (accepts != null && accepts.length() > 200) {
            accepts = accepts.substring(0, 200);
        }
        var info = new RequestInfo(UUID.randomUUID().toString(), caller(request), userAgent, accepts);
        var started = System.nanoTime();
        RequestInfo.set(info);
        MDC.put("request_id", info.requestId());
        response.setHeader("X-Request-ID", info.requestId());
        try {
            chain.doFilter(request, response);
        } finally {
            var took = Duration.ofNanos(System.nanoTime() - started);
            log(request, response, info, took.toMillis());
            count(request, response, took);
            MDC.remove("request_id");
            RequestInfo.clear();
        }
    }

    /**
     * Counts the request under the names the shared alerts and browser tests know. Addresses are grouped by pattern,
     * so that no label holds anything a person typed. A live connection's length says nothing about speed.
     */
    private void count(HttpServletRequest request, HttpServletResponse response, Duration took) {
        var pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        var route = pattern == null ? "unmatched" : pattern.toString();
        var method = METHODS.contains(request.getMethod()) ? request.getMethod() : "other";
        meters.counter("starterkit.http.requests", "method", method, "route", route,
                "status", Integer.toString(response.getStatus())).increment();
        if (!route.endsWith("/stream")) {
            Timer.builder("starterkit.http.request.duration").tags("method", method, "route", route)
                    .serviceLevelObjectives(BUCKETS).register(meters).record(took);
        }
    }

    /** X-Forwarded-For is believed only when the connection comes from a trusted proxy, and only as far as one does. */
    InetAddress caller(HttpServletRequest request) {
        var address = AddressRange.literal(request.getRemoteAddr()).orElse(null);
        if (address == null || !trusted(address)) {
            return address;
        }
        var forwarded = String.join(",", java.util.Collections.list(request.getHeaders("X-Forwarded-For"))).split(",");
        for (var i = forwarded.length - 1; i >= 0; i--) {
            var hop = AddressRange.literal(forwarded[i].strip()).orElse(null);
            if (hop == null) {
                break;
            }
            address = hop;
            if (!trusted(hop)) {
                break;
            }
        }
        return address;
    }

    private boolean trusted(InetAddress address) {
        return settings.trustedProxies().stream().anyMatch(range -> range.contains(address));
    }

    private void log(HttpServletRequest request, HttpServletResponse response, RequestInfo info, long millis) {
        // The pattern, such as /teams/{teamId}, groups requests; unknown addresses are not echoed.
        var pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        var route = pattern == null ? "" : pattern.toString();
        var status = response.getStatus();
        var health = route.equals("/healthz") || route.equals("/readyz");
        var line = status >= 500 ? LOG.atError() : health ? LOG.atDebug() : LOG.atInfo();
        line.addKeyValue("method", request.getMethod())
                .addKeyValue("route", route)
                .addKeyValue("status", status)
                .addKeyValue("duration_ms", millis)
                .addKeyValue("ip", info.address() == null ? "" : info.address().getHostAddress())
                .log("request");
    }
}
