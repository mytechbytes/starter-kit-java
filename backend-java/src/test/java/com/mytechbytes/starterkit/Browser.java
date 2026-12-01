package com.mytechbytes.starterkit;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Something like a browser on the application's own pages: it keeps cookies and says where requests come from. */
class Browser {

    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static int next = 10;

    final Map<String, String> cookies = new LinkedHashMap<>();
    /** The Set-Cookie headers of the last answer. */
    List<String> set = List.of();
    private final String base;
    private final String origin;
    /** Each browser is its own caller, so that limits count them apart. */
    String address;
    String agent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/130.0 Safari/537.36";

    Browser(int port, String origin) {
        this.base = "http://127.0.0.1:" + port;
        this.origin = origin;
        synchronized (Browser.class) {
            next++;
            address = "198.18." + (next / 250) + "." + (next % 250 + 1);
        }
    }

    HttpResponse<String> send(String method, String path, String body, String... more) {
        var request = HttpRequest.newBuilder(URI.create(base + path)).method(method,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        var headers = new ArrayList<>(List.of("X-Forwarded-For", address, "User-Agent", agent));
        if (!method.equals("GET")) {
            headers.addAll(List.of("X-Requested-With", "test", "Origin", origin));
        }
        if (body != null && !List.of(more).contains("Content-Type")) {
            headers.addAll(List.of("Content-Type", "application/json"));
        }
        if (!cookies.isEmpty()) {
            headers.addAll(List.of("Cookie", cookies.entrySet().stream().map(c -> c.getKey() + "=" + c.getValue())
                    .collect(Collectors.joining("; "))));
        }
        headers.addAll(List.of(more));
        request.headers(headers.toArray(String[]::new));
        try {
            var response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
            set = response.headers().allValues("Set-Cookie");
            for (var header : set) {
                var pair = header.split(";", 2)[0].split("=", 2);
                if (pair[1].isEmpty() || header.contains("Max-Age=0")) {
                    cookies.remove(pair[0]);
                } else {
                    cookies.put(pair[0], pair[1]);
                }
            }
            return response;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    HttpResponse<String> get(String path) {
        return send("GET", "/api/v1" + path, null);
    }

    HttpResponse<String> post(String path, String body) {
        return send("POST", "/api/v1" + path, body);
    }
}
