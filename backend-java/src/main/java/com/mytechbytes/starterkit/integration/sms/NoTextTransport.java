package com.mytechbytes.starterkit.integration.sms;

/** Used where text messages are switched off: signing in by mobile number is then not offered. */
public class NoTextTransport implements TextTransport {

    @Override
    public void send(String to, String text) {
        throw new IllegalStateException("text messages are switched off");
    }

    @Override
    public boolean available() {
        return false;
    }
}
