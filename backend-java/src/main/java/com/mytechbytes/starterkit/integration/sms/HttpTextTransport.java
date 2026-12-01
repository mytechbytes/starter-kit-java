package com.mytechbytes.starterkit.integration.sms;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** What gateways reached over HTTP share. */
abstract class HttpTextTransport implements TextTransport {

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    void send(HttpRequest.Builder request) throws IOException, InterruptedException {
        var status = client.send(request.timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.discarding())
                .statusCode();
        if (status < 200 || status >= 300) {
            // The answer's text is left out: gateways repeat the message, which holds a code.
            throw new IOException("the text message gateway answered " + status);
        }
    }
}
