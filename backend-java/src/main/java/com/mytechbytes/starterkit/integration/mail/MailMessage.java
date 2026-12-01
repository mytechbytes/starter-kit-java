package com.mytechbytes.starterkit.integration.mail;

/** One email in plain text. */
public record MailMessage(String to, String subject, String text) {
}
