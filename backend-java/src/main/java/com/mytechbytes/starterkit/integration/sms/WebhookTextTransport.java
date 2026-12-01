package com.mytechbytes.starterkit.integration.sms;

import java.net.URI;
import java.net.http.HttpRequest;
import java.util.Map;

import com.mytechbytes.starterkit.config.Settings;
import tools.jackson.databind.json.JsonMapper;

/** Posts {"to", "message"} to an address of yours, which passes it to any gateway. */
public class WebhookTextTransport extends HttpTextTransport {

    private final Settings.Sms sms;
    private final JsonMapper json;

    public WebhookTextTransport(Settings.Sms sms, JsonMapper json) {
        this.sms = sms;
        this.json = json;
    }

    @Override
    public void send(String to, String text) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(sms.webhookUrl()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("to", to, "message", text))));
        if (!sms.webhookToken().isEmpty()) {
            request.header("Authorization", "Bearer " + sms.webhookToken());
        }
        send(request);
    }
}
