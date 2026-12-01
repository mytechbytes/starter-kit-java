package com.mytechbytes.starterkit.integration.sms;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.stream.Collectors;

import com.mytechbytes.starterkit.config.Settings;

/** Sends through Twilio's Messages interface. */
public class TwilioTextTransport extends HttpTextTransport {

    private final Settings.Sms sms;
    private final String base;

    public TwilioTextTransport(Settings.Sms sms) {
        this(sms, "https://api.twilio.com");
    }

    TwilioTextTransport(Settings.Sms sms, String base) {
        this.sms = sms;
        this.base = base;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @Override
    public void send(String to, String text) throws Exception {
        var form = new LinkedHashMap<String, String>();
        form.put("To", to);
        // A messaging service id may stand in place of a number.
        form.put(sms.twilioFrom().startsWith("MG") ? "MessagingServiceSid" : "From", sms.twilioFrom());
        form.put("Body", text);
        var body = form.entrySet().stream().map(e -> e.getKey() + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        var credentials = Base64.getEncoder().encodeToString(
                (sms.twilioAccountSid() + ":" + sms.twilioAuthToken()).getBytes(StandardCharsets.UTF_8));
        send(HttpRequest.newBuilder(URI.create(base + "/2010-04-01/Accounts/" + encode(sms.twilioAccountSid())
                + "/Messages.json"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Authorization", "Basic " + credentials)
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }
}
