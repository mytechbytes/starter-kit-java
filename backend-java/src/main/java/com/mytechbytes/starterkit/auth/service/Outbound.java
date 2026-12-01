package com.mytechbytes.starterkit.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.users.dto.Account;
import org.springframework.stereotype.Component;

/** The messages of joining and signing in, and the links in them. */
@Component
class Outbound {

    private final Notifier notifier;
    private final Translator translator;
    private final Clock clock;
    private final String origin;

    Outbound(Notifier notifier, Translator translator, Clock clock, Settings settings) {
        this.notifier = notifier;
        this.translator = translator;
        this.clock = clock;
        this.origin = settings.appOrigin();
    }

    /** An address of the application with a token after the "#", which browsers never send to a server. */
    String link(String path, String token) {
        return token == null ? origin + path : origin + path + "#token=" + token;
    }

    /** Sends to an address, whatever anyone chose. language is the account's, or the one being asked in. */
    void send(Channel channel, String to, UUID userId, Event event, Map<String, String> data, Duration lifetime,
            Account account) {
        var language = account != null ? account.language()
                : translator.choose(RequestInfo.current().map(RequestInfo::accepts).orElse(null));
        notifier.send(channel, to, userId, event, data, lifetime == null ? null : clock.instant().plus(lifetime),
                language);
    }

    /** Tells an account's owner of a change to it, at the address it had when {@code before} was read. */
    void tellAt(Account before, Event event, Map<String, String> data) {
        notifier.notifyOfChange(event, before, data, "/settings/security");
    }

    /** Tells an account's owner news of it, on the channels they have left on. */
    void tell(UUID userId, Event event, Map<String, String> data, String path) {
        notifier.notify(event, userId, data, path);
    }
}
