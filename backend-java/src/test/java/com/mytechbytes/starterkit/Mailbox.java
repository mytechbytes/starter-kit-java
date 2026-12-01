package com.mytechbytes.starterkit;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.integration.mail.MailMessage;
import com.mytechbytes.starterkit.integration.mail.MailTransport;
import com.mytechbytes.starterkit.notifications.service.Dispatcher;

/** Stands for the mail server: keeps what would have been sent, and can be made to fail. */
class Mailbox implements MailTransport {

    private final List<MailMessage> received = new CopyOnWriteArrayList<>();
    volatile boolean down;

    @Override
    public void send(MailMessage message) throws Exception {
        if (down) {
            throw new java.io.IOException("the mail server is down");
        }
        received.add(message);
    }

    void clear() {
        received.clear();
        down = false;
    }

    /** Sends what is queued, as the worker would, and returns what has arrived for an address. */
    List<MailMessage> to(Dispatcher dispatcher, String address) {
        while (dispatcher.deliverDue() > 0) {
            // until nothing is due
        }
        return received.stream().filter(message -> message.to().equalsIgnoreCase(address)).toList();
    }

    /** What the newest message to an address holds in the first group of a pattern. */
    String find(Dispatcher dispatcher, String address, String pattern) {
        var messages = to(dispatcher, address);
        for (var i = messages.size() - 1; i >= 0; i--) {
            var found = Pattern.compile(pattern).matcher(messages.get(i).text());
            if (found.find()) {
                return found.group(1);
            }
        }
        throw new AssertionError("no message to " + address + " holds " + pattern + ": " + messages);
    }
}
