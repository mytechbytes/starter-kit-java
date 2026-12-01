package com.mytechbytes.starterkit.integration.mail;

/** Delivers email. Replace it to use a provider's own interface. A failure is thrown, and the message tried again. */
public interface MailTransport {

    void send(MailMessage message) throws Exception;
}
