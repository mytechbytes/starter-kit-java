package com.mytechbytes.starterkit.integration.sms;

import com.mytechbytes.starterkit.integration.mail.MailMessage;
import com.mytechbytes.starterkit.integration.mail.MailTransport;

/**
 * For development only: turns a text message into an email to &lt;number&gt;@sms.test, to be read in a mail catcher.
 */
public class MailboxTextTransport implements TextTransport {

    private final MailTransport mail;

    public MailboxTextTransport(MailTransport mail) {
        this.mail = mail;
    }

    @Override
    public void send(String to, String text) throws Exception {
        mail.send(new MailMessage(to.replaceFirst("^\\+", "") + "@sms.test", "Text message to " + to, text));
    }
}
