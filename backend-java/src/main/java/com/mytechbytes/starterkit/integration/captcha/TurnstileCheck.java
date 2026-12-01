package com.mytechbytes.starterkit.integration.captcha;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.mytechbytes.starterkit.config.Settings;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cloudflare Turnstile asks in the browser; this has Turnstile confirm what the browser brought back, as
 * https://developers.cloudflare.com/turnstile/get-started/server-side-validation/ describes.
 */
public class TurnstileCheck implements HumanCheck {

    private static final String VERIFY = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
    /** The longest answer Turnstile makes. */
    private static final int MAX_ANSWER = 2048;
    private static final Set<String> NOT_SHOWN =
            Set.of("invalid-input-response", "timeout-or-duplicate", "missing-input-response");

    private final Settings.Turnstile keys;
    private final JsonMapper json;
    // The secret goes with the request, so a redirect is not followed.
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public TurnstileCheck(Settings.Turnstile keys, JsonMapper json) {
        this.keys = keys;
        this.json = json;
    }

    @Override
    public Optional<String> siteKey() {
        return Optional.of(keys.siteKey());
    }

    @Override
    public void verify(String answer, String action, String address) throws Exception {
        if (answer == null || answer.isEmpty() || answer.length() > MAX_ANSWER) {
            throw new Failed();
        }
        var form = new LinkedHashMap<String, String>();
        form.put("secret", keys.secretKey());
        form.put("response", answer);
        if (address != null) {
            form.put("remoteip", address);
        }
        var body = form.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        var url = keys.verifyUrl().isEmpty() ? VERIFY : keys.verifyUrl();
        var response = client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofInputStream());
        byte[] data;
        try (var in = response.body()) {
            data = in.readNBytes(64 << 10);
        }
        // A refusal comes with an answer too, so the answer is read whatever the status.
        var said = json.readTree(data);
        if (!said.path("success").asBoolean(false) || response.statusCode() != 200) {
            for (var code : said.path("error-codes")) {
                if (NOT_SHOWN.contains(code.asString(""))) {
                    throw new Failed();
                }
            }
            // A wrong secret, or Turnstile's own fault: put right here, not by the person.
            throw new IOException("turnstile answered " + response.statusCode() + " " + said.path("error-codes"));
        }
        // An answer given for one form does not pass another. Test keys name none.
        var named = said.path("action").asString("");
        if (!named.isEmpty() && !named.equals(action)) {
            throw new Failed();
        }
    }
}
