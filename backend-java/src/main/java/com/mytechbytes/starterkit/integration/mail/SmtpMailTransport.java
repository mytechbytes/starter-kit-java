package com.mytechbytes.starterkit.integration.mail;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Date;
import java.util.Properties;

import com.mytechbytes.starterkit.config.Settings;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/** Sends through a mail server. With "starttls" it never falls back to sending in the clear. */
public class SmtpMailTransport implements MailTransport {

    private final Settings.Mail mail;
    private final Clock clock;

    public SmtpMailTransport(Settings.Mail mail, Clock clock) {
        this.mail = mail;
        this.clock = clock;
    }

    Properties properties() {
        var protocol = mail.tls().equals("tls") ? "smtps" : "smtp";
        var properties = new Properties();
        properties.put("mail.transport.protocol", protocol);
        var prefix = "mail." + protocol + ".";
        properties.put(prefix + "host", mail.host());
        properties.put(prefix + "port", String.valueOf(mail.port()));
        properties.put(prefix + "connectiontimeout", "15000");
        properties.put(prefix + "timeout", "30000");
        properties.put(prefix + "writetimeout", "30000");
        properties.put(prefix + "ssl.checkserveridentity", "true");
        properties.put(prefix + "ssl.protocols", "TLSv1.3 TLSv1.2");
        if (mail.tls().equals("starttls")) {
            properties.put(prefix + "starttls.enable", "true");
            properties.put(prefix + "starttls.required", "true");
        }
        if (!mail.username().isEmpty()) {
            properties.put(prefix + "auth", "true");
        }
        return properties;
    }

    @Override
    public void send(MailMessage message) throws Exception {
        var session = Session.getInstance(properties());
        var mime = new MimeMessage(session);
        mime.setFrom(new InternetAddress(mail.from(), true));
        mime.setRecipient(Message.RecipientType.TO, new InternetAddress(message.to(), true));
        // A line break in a header would let its text add headers of its own.
        mime.setSubject(message.subject().replaceAll("[\\r\\n]+", " "), StandardCharsets.UTF_8.name());
        mime.setText(message.text(), StandardCharsets.UTF_8.name());
        mime.setSentDate(Date.from(clock.instant()));
        mime.setHeader("Auto-Submitted", "auto-generated");
        mime.saveChanges();
        try (var transport = session.getTransport()) {
            if (mail.username().isEmpty()) {
                transport.connect();
            } else {
                transport.connect(mail.username(), mail.password());
            }
            transport.sendMessage(mime, mime.getAllRecipients());
        }
    }
}
