package com.mytechbytes.starterkit.integration.push;

import java.time.Duration;
import java.util.Optional;

/** Browsers are not pushed to. */
public class NoPushSender implements PushSender {

    @Override
    public Optional<String> publicKey() {
        return Optional.empty();
    }

    @Override
    public void check(Subscription to) throws Unusable {
        throw new Unusable("browser notifications are switched off");
    }

    @Override
    public void send(Subscription to, byte[] payload, Duration keep) throws Unusable {
        check(to);
    }
}
