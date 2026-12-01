package com.mytechbytes.starterkit.notifications.service;

import java.util.ArrayList;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.notifications.repository.NotificationRepository;
import com.mytechbytes.starterkit.notifications.service.Catalogue.Wording;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Writes messages from their wording. Only plain placeholders, such as {{.Name}}, are filled in. */
@Component
public class Templates {

    private static final Logger LOG = LoggerFactory.getLogger(Templates.class);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*\\.([A-Za-z][A-Za-z0-9]*)\\s*}}");
    public static final String SOURCE = "en";

    private final Catalogue catalogue;
    private final NotificationRepository stored;

    Templates(Catalogue catalogue, NotificationRepository stored) {
        this.catalogue = catalogue;
        this.stored = stored;
    }

    /** Fills a wording. A value it names and the data lacks is a mistake, not an empty space. */
    static Wording fill(Wording wording, Map<String, String> data) {
        var subject = one(wording.subject(), data).replaceAll("[\\r\\n]+", " ");
        return new Wording(subject, one(wording.body(), data));
    }

    private static String one(String text, Map<String, String> data) {
        var matcher = PLACEHOLDER.matcher(text);
        var out = new StringBuilder();
        while (matcher.find()) {
            var value = data.get(matcher.group(1));
            if (value == null) {
                throw new IllegalArgumentException("the message has no value for " + matcher.group(1));
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        return matcher.appendTail(out).toString();
    }

    /**
     * The wording of an event on a channel in a language: what an administrator wrote there, else what comes with the
     * program there, else the same in English. Changed wording that cannot be filled is passed over: a message, and
     * the change that causes it, must not fail for how it was reworded.
     */
    public Wording write(String event, String channel, String language, Map<String, String> data) {
        var definition = catalogue.find(event).orElseThrow(() -> new IllegalArgumentException("unknown event " + event));
        var wordings = definition.wording().get(channel);
        if (wordings == null) {
            throw new IllegalArgumentException(event + " has no message on " + channel);
        }
        var languages = new ArrayList<String>();
        languages.add(language);
        if (!language.equals(SOURCE)) {
            languages.add(SOURCE);
        }
        for (var tongue : languages) {
            var changed = stored.changedWording(event, channel, tongue);
            if (!changed.isEmpty()) {
                try {
                    return fill(new Wording((String) changed.getFirst()[0], (String) changed.getFirst()[1]), data);
                } catch (IllegalArgumentException e) {
                    LOG.error("changed wording of {} on {} cannot be filled, using the built-in one", event, channel);
                }
            }
            var built = wordings.get(tongue);
            if (built != null) {
                return fill(built, data);
            }
        }
        throw new IllegalStateException(event + " has no wording on " + channel);
    }
}
