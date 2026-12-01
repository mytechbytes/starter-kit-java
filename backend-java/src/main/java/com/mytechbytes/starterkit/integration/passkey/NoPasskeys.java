package com.mytechbytes.starterkit.integration.passkey;

import java.util.function.Function;

/** Browsers offer passkeys to a host name only; an application reached by a number has none. */
public class NoPasskeys implements PasskeyCeremonies {

    private static IllegalStateException none() {
        return new IllegalStateException("passkeys need a host name");
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public Question register(Person person) {
        throw none();
    }

    @Override
    public Credential registered(String state, String answer) {
        throw none();
    }

    @Override
    public Question signIn() {
        throw none();
    }

    @Override
    public Credential signedIn(String state, String answer, Function<byte[], Person> find) {
        throw none();
    }

    @Override
    public Question confirm(Person person) {
        throw none();
    }

    @Override
    public Credential confirmed(Person person, String state, String answer) {
        throw none();
    }
}
