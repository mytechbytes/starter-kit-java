package com.mytechbytes.starterkit.integration.push;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;

/** Sends notifications to browsers. */
public interface PushSender {

    /** The push service no longer knows the subscription: it should be forgotten. */
    final class Gone extends Exception {
        public Gone() {
            super("the browser's subscription no longer exists");
        }
    }

    /** A subscription that cannot be used. Trying again changes nothing. */
    final class Unusable extends Exception {
        public Unusable(String why) {
            super(why);
        }
    }

    /** What a browser subscribes with; nothing where pushing is not set up. */
    Optional<String> publicKey();

    /** Refuses a subscription that could not be sent to. */
    void check(Subscription to) throws Unusable;

    /** Has the push service keep the message for at most {@code keep}. No failure it throws holds the address. */
    void send(Subscription to, byte[] payload, Duration keep) throws Gone, Unusable, IOException;
}
