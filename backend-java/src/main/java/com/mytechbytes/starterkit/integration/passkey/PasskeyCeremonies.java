package com.mytechbytes.starterkit.integration.passkey;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * What the application needs of passkeys (WebAuthn): the questions a browser is asked, and the checking of what it
 * answers. Every question asks the device to make sure of its user, by fingerprint, face or PIN, and an answer that
 * does not say it did is refused.
 */
public interface PasskeyCeremonies {

    /** A passkey as it is kept: its name for itself, what is needed to check its answers, and whether it is backed up. */
    record Credential(byte[] id, String data, boolean synced) {
    }

    /** A person as a passkey knows them. The handle is kept on the device and says nothing about the person. */
    record Person(byte[] handle, String name, String displayName, List<Credential> credentials) {
    }

    /** What the browser is asked, and what must be kept to check the answer. */
    record Question(Map<String, Object> options, String state) {
    }

    /** An answer that does not hold. */
    final class Rejected extends Exception {
        public Rejected(String why) {
            super(why);
        }
    }

    /** A passkey counted backwards, as a copy of it would. */
    final class Copied extends Exception {
        public Copied() {
            super("this passkey may have been copied");
        }
    }

    /** False where the application's address cannot have passkeys. */
    boolean available();

    /** Asks for a new passkey. A device holding one of the person's already declines. */
    Question register(Person person);

    /** Checks the browser's answer, given as JSON, and returns the passkey made. */
    Credential registered(String state, String answer) throws Rejected;

    /** Asks whoever is there for any passkey of theirs. */
    Question signIn();

    /**
     * Checks an answer to {@link #signIn}. {@code find} returns the person a handle is of, or null for none. Returns
     * the passkey used, as it is now to be kept.
     */
    Credential signedIn(String state, String answer, Function<byte[], Person> find) throws Rejected, Copied;

    /** Asks one person for one of their passkeys. */
    Question confirm(Person person);

    Credential confirmed(Person person, String state, String answer) throws Rejected, Copied;
}
