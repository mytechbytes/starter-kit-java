package com.mytechbytes.starterkit.auth.controller;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import com.mytechbytes.starterkit.auth.service.ProviderService;
import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.security.controller.SessionCookies;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** The browser's journey to Google, Microsoft or Apple and back. These answer by sending it to a screen. */
@RestController
@RequestMapping("/api/v1/auth/oauth/{provider}")
class ProviderController {

    private static final Logger LOG = LoggerFactory.getLogger(ProviderController.class);

    private final ProviderService providers;
    private final SessionCookies cookies;
    private final FlowCookies flows;
    private final JsonMapper json;
    private final String origin;

    ProviderController(ProviderService providers, SessionCookies cookies, FlowCookies flows, JsonMapper json,
            Settings settings) {
        this.providers = providers;
        this.cookies = cookies;
        this.flows = flows;
        this.json = json;
        this.origin = settings.appOrigin();
    }

    private ResponseEntity<Void> to(String url) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(url)).build();
    }

    private ResponseEntity<Void> toScreen(String path, Map<String, String> query) {
        var words = query.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        var safe = ProviderService.safeNext(path);
        var url = origin + safe.replace(" ", "%20").replace("\"", "%22");
        return to(words.isEmpty() ? url : url + (safe.contains("?") ? "&" : "?") + words);
    }

    private static Map<String, String> next(String next) {
        var query = new LinkedHashMap<String, String>();
        if (next != null && !next.isEmpty() && !next.equals("/")) {
            query.put("next", next);
        }
        return query;
    }

    private ResponseEntity<Void> toProblem(String next, String problem) {
        var query = next(next);
        query.put("error", problem);
        return toScreen("/auth/callback", query);
    }

    @OpenToAll
    @GetMapping("/start")
    ResponseEntity<Void> start(@PathVariable String provider, HttpServletRequest request, HttpServletResponse response) {
        try {
            var departure = providers.start(provider, request.getParameter("next"),
                    "1".equals(request.getParameter("remember")),
                    "1".equals(request.getParameter("link")) ? flows.value(request, FlowCookies.LINK) : null);
            flows.depart(response, departure.binding(), departure.formPost());
            return to(departure.url());
        } catch (ApiException refusal) {
            return toProblem("", refusal.code().wire().equals("feature_disabled") ? "switched_off" : "failed");
        } catch (RuntimeException e) {
            LOG.error("sign-in with a provider failed: {}", e.getClass().getSimpleName());
            return toProblem("", "failed");
        }
    }

    @OpenToAll
    @GetMapping("/callback")
    ResponseEntity<Void> returned(@PathVariable String provider, HttpServletRequest request,
            HttpServletResponse response) {
        return arrive(provider, request, response);
    }

    /** Posted by the provider's page, from its own site: the state it brings and the browser's cookie protect it. */
    @OpenToAll
    @PostMapping("/callback")
    ResponseEntity<Void> posted(@PathVariable String provider, HttpServletRequest request,
            HttpServletResponse response) {
        return arrive(provider, request, response);
    }

    private static String parameter(HttpServletRequest request, String name) {
        // A form post is read from its body alone, a redirect from its address.
        if (request.getMethod().equals("POST") && request.getQueryString() != null) {
            return "";
        }
        var value = request.getParameter(name);
        return value == null || value.length() > 8192 ? "" : value;
    }

    private ResponseEntity<Void> arrive(String provider, HttpServletRequest request, HttpServletResponse response) {
        var first = "";
        var last = "";
        var user = parameter(request, "user");
        if (!user.isEmpty()) {
            try {
                var name = json.readTree(user).path("name");
                first = name.path("firstName").asString("");
                last = name.path("lastName").asString("");
            } catch (RuntimeException e) {
                // Apple's name is a courtesy: without it the person types it.
            }
        }
        var back = new ProviderService.Return(parameter(request, "state"), parameter(request, "code"),
                parameter(request, "error"), flows.value(request, FlowCookies.BINDING), first, last);
        ProviderService.Arrival arrival;
        try {
            arrival = providers.finish(provider, back);
        } catch (RuntimeException e) {
            LOG.error("sign-in with a provider failed: {}", e.getClass().getSimpleName());
            return toProblem("", "failed");
        } finally {
            flows.clear(response, FlowCookies.BINDING);
        }
        if (arrival.problem() != null) {
            return toProblem(arrival.next(), arrival.problem());
        }
        var result = arrival.result();
        return switch (result.outcome()) {
            case SIGNED_IN -> {
                cookies.set(response, result.tokens());
                flows.clear(response, FlowCookies.LINK);
                yield toScreen(arrival.next(), Map.of());
            }
            case REGISTRATION_REQUIRED -> {
                flows.set(response, FlowCookies.REGISTRATION, result.pending(), Duration.ofMinutes(30), "Lax");
                yield toScreen("/complete-profile", next(arrival.next()));
            }
            case LINK_REQUIRED -> {
                flows.set(response, FlowCookies.LINK, result.pending(), ProviderService.LINK_LIFETIME, "Lax");
                yield toScreen("/link-account", next(arrival.next()));
            }
            case SECOND_STEP_REQUIRED -> {
                flows.set(response, FlowCookies.CHALLENGE, result.pending(), Duration.ofMinutes(5), "Lax");
                flows.clear(response, FlowCookies.LINK);
                yield toScreen("/two-factor", next(arrival.next()));
            }
            case LINKED -> toScreen(arrival.next(), Map.of("linked", provider));
            default -> toProblem(arrival.next(), "failed");
        };
    }
}
