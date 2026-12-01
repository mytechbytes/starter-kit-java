package com.mytechbytes.starterkit.integration.sms;

/** Delivers a text message to a number in international form, such as +919000000000. One strategy for each way. */
public interface TextTransport {

    void send(String to, String text) throws Exception;

    /** Whether text messages can be sent at all. */
    default boolean available() {
        return true;
    }
}
