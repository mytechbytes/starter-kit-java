package com.mytechbytes.starterkit.notifications.service;

import com.mytechbytes.starterkit.notifications.dto.Reason;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.common.crypto.SecretBox;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.integration.sms.TextTransport;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.entity.Delivery;
import com.mytechbytes.starterkit.notifications.entity.NotificationEntity;
import com.mytechbytes.starterkit.notifications.repository.DeliveryRepository;
import com.mytechbytes.starterkit.notifications.repository.NotificationRepository;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tells people things. The notification and a delivery for each other channel are stored with the change they tell of,
 * so that neither happens without the other; the worker sends the deliveries afterwards.
 */
@Service
@Transactional
public class Notifier {

    /** Variables filled with words of the program's own, which are translated as the message is. */
    private static final List<String> PHRASES = List.of("Change", "Devices", "Role");
    /** Variables that hold a day or a moment, spelled in the reader's language. */
    private static final List<String> DATED = List.of("Due", "Time", "Until");
    private static final String[] HINDI_MONTHS = {"जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त",
            "सितंबर", "अक्तूबर", "नवंबर", "दिसंबर"};

    private final Catalogue catalogue;
    private final Templates templates;
    private final NotificationRepository notifications;
    private final DeliveryRepository deliveries;
    private final UserService users;
    private final PlatformSettings platform;
    private final Translator translator;
    private final TextTransport texts;
    private final SecretBox box;
    private final JsonMapper json;
    private final PushDevices devices;
    private final NotificationHub hub;
    private final Clock clock;
    private final String origin;

    Notifier(Catalogue catalogue, Templates templates, NotificationRepository notifications,
            DeliveryRepository deliveries, UserService users, PlatformSettings platform, Translator translator,
            TextTransport texts, SecretBox box, JsonMapper json, PushDevices devices, NotificationHub hub,
            Clock clock, Settings settings) {
        this.devices = devices;
        this.hub = hub;
        this.catalogue = catalogue;
        this.templates = templates;
        this.notifications = notifications;
        this.deliveries = deliveries;
        this.users = users;
        this.platform = platform;
        this.translator = translator;
        this.texts = texts;
        this.box = box;
        this.json = json;
        this.clock = clock;
        this.origin = settings.appOrigin();
    }

    private static String spellDay(String language, LocalDate day) {
        if (language.equals("hi")) {
            return day.getDayOfMonth() + " " + HINDI_MONTHS[day.getMonthValue() - 1] + " " + day.getYear();
        }
        return day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH));
    }

    private static String spelled(String language, String value) {
        try {
            if (value.length() == 10) {
                return spellDay(language, LocalDate.parse(value));
            }
            var moment = Instant.parse(value).atZone(ZoneOffset.UTC);
            var time = moment.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)) + " UTC";
            return language.equals("hi") ? spellDay(language, moment.toLocalDate()) + ", " + time
                    : moment.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) + ", " + time;
        } catch (DateTimeParseException e) {
            return value;
        }
    }

    private Map<String, String> worded(String language, Map<String, String> data) {
        var out = new HashMap<>(data);
        for (var name : DATED) {
            out.computeIfPresent(name, (key, value) -> spelled(language, value));
        }
        for (var name : PHRASES) {
            out.computeIfPresent(name, (key, value) -> translator.phrase(language, value));
        }
        return out;
    }

    /** Queues a message to an address, whatever anyone chose: for what joining and recovery cannot do without. */
    public void send(Channel channel, String to, UUID userId, Reason event, Map<String, String> data, Instant expires,
            String language) {
        var all = new HashMap<>(data);
        all.putIfAbsent("App", platform.workspaceName());
        store(channel, to, userId, event, templates.write(event.key(), channel.stored(), language,
                worded(language, all)), expires, null);
    }

    private void store(Channel channel, String to, UUID userId, Reason event, Catalogue.Wording wording, Instant expires,
            UUID notificationId) {
        store(channel, to, userId, event, Map.of("subject", wording.subject(), "text", wording.body()), expires,
                notificationId);
    }

    private void store(Channel channel, String to, UUID userId, Reason event, Map<String, Object> said,
            Instant expires, UUID notificationId) {
        var id = Ids.next();
        var content = json.writeValueAsBytes(said);
        deliveries.save(new Delivery(id, userId, channel.stored(), to, event.key(),
                box.seal(content, context(id)), clock.instant(), expires, notificationId));
    }

    /** Binds a sealed message to its own record. */
    static byte[] context(UUID delivery) {
        return ("delivery:" + delivery).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Removes everything kept about telling a person things, for one who is being deleted: it holds addresses, numbers
     * and what happened to them.
     */
    public void erase(UUID userId) {
        deliveries.removeOf(userId);
        notifications.removeAll(userId);
        notifications.removeChoices(userId);
        devices.removeAll(userId);
    }

    /** Tells open screens, once the notification is really there. */
    private void announce(UUID userId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                hub.publish(userId);
            }
        });
    }

    /** Queues a notification for each of the person's browsers, worded as it is inside the application. */
    private void push(Reason event, UUID userId, Catalogue.Wording written, String path, UUID notificationId) {
        for (var target : devices.targets(userId)) {
            store(Channel.PUSH, target.name(), userId, event, Map.of("subject", written.subject(), "text",
                    written.body(), "to", target.subscription(), "link", path), null, notificationId);
        }
    }

    /**
     * Tells a person something on the channels the event uses and the person has not turned off. {@code path} is where
     * in the application the news leads; empty for nowhere.
     */
    public void notify(Reason event, UUID userId, Map<String, String> data, String path) {
        notify(event, userId, data, path, null);
    }

    /** {@link #notify} for news that concerns a team. */
    public void notify(Reason event, UUID userId, Map<String, String> data, String path, UUID teamId) {
        users.find(userId).ifPresent(to -> tell(event, to, to.email(), data, path, teamId));
    }

    /**
     * {@link #notify} for news of a change to an account: by email at the address the account had when {@code before}
     * was read, if it had one, so that a changed address is told to its old owner.
     */
    public void notifyOfChange(Reason event, Account before, Map<String, String> data, String path) {
        users.find(before.id()).ifPresent(to -> tell(event, to, before.email(), data, path, null));
    }

    private void tell(Reason event, Account to, String email, Map<String, String> data, String path, UUID teamId) {
        var userId = to.id();
        var definition = catalogue.find(event.key()).orElseThrow();
        var language = to.language();
        var all = new HashMap<String, String>();
        all.put("App", platform.workspaceName());
        all.put("Name", to.displayName());
        all.put("Reset", origin + "/forgot-password");
        all.put("Link", origin + path);
        all.putAll(data);
        var shown = worded(language, all);
        var choices = notifications.choicesOf(userId);
        UUID kept = null;
        // The application first, so that what goes by other channels can name the notification.
        for (var channel : Channel.values()) {
            if (!definition.wording().containsKey(channel.stored())
                    || !wanted(definition.category(), channel.stored(), choices)) {
                continue;
            }
            if (channel == Channel.IN_APP) {
                var written = templates.write(event.key(), channel.stored(), language, shown);
                kept = Ids.next();
                notifications.save(new NotificationEntity(kept, userId, teamId, definition.category(), event.key(),
                        written.subject(), written.body(), path.isEmpty() ? null : path, clock.instant()));
                announce(userId);
                continue;
            }
            if (channel == Channel.PUSH) {
                continue; // browsers follow what is shown in the application, below
            }
            var address = channel == Channel.EMAIL ? email : texts.available() ? to.phone() : null;
            if (address != null) {
                store(channel, address, userId, event,
                        templates.write(event.key(), channel.stored(), language, shown), null, kept);
            }
        }
        // What is shown inside the application can also be pushed to the person's browsers.
        if (kept != null && devices.available()
                && wanted(definition.category(), Channel.PUSH.stored(), choices)) {
            push(event, userId, templates.write(event.key(), Channel.IN_APP.stored(), language, shown), path, kept);
        }
    }

    /** A choice nobody can make. */
    static boolean locked(String category, String channel) {
        return category.equals("security") && (channel.equals("in_app") || channel.equals("email"));
    }

    /**
     * Whether news of a category goes to a person on a channel. Joining and recovery always do. Security alerts reach
     * the application and the mailbox, so that whoever got into an account cannot silence the warnings of it. Text
     * messages cost money, so they are asked for.
     */
    static boolean wanted(String category, String channel, List<Object[]> choices) {
        if (category.equals("account") || locked(category, channel)) {
            return true;
        }
        for (var choice : choices) {
            if (choice[0].equals(category) && choice[1].equals(channel)) {
                return (Boolean) choice[2];
            }
        }
        return !channel.equals("sms");
    }
}
