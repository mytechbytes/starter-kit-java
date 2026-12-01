package com.mytechbytes.starterkit.notifications.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.integration.sms.TextTransport;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.dto.Chosen;
import com.mytechbytes.starterkit.notifications.dto.NotificationResponse;
import com.mytechbytes.starterkit.notifications.dto.Preferences;
import com.mytechbytes.starterkit.notifications.repository.NotificationLists;
import com.mytechbytes.starterkit.notifications.repository.NotificationRepository;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** A person's own notifications and choices. Every method concerns one person's own. */
@Service
public class NotificationCenter {

    private static final List<String> STATUSES = List.of("", "unread", "read", "archived", "all");
    /** How many notifications one request can change. */
    private static final int MAX_IDS = 100;

    private final NotificationRepository notifications;
    private final NotificationLists lists;
    private final Catalogue catalogue;
    private final PushDevices devices;
    private final NotificationHub hub;
    private final UserService users;
    private final TextTransport texts;
    private final TransactionTemplate transaction;

    NotificationCenter(NotificationRepository notifications, NotificationLists lists, Catalogue catalogue,
            PushDevices devices, NotificationHub hub, UserService users, TextTransport texts,
            TransactionTemplate transaction) {
        this.notifications = notifications;
        this.lists = lists;
        this.catalogue = catalogue;
        this.devices = devices;
        this.hub = hub;
        this.users = users;
        this.texts = texts;
        this.transaction = transaction;
    }

    private static ApiException problem(String field, Message message) {
        return ApiException.invalid(Map.of(field, message), message);
    }

    public ListPage<NotificationResponse> list(UUID userId, String status, String category, String search,
            ListQuery query) {
        var wanted = status == null ? "" : status;
        if (!STATUSES.contains(wanted)) {
            throw problem("status", Message.NOTIFICATION_STATUS);
        }
        var of = category == null ? "" : category;
        if (!of.isEmpty() && !of.equals("account")
                && catalogue.categories().stream().noneMatch(c -> c.key().equals(of))) {
            throw problem("category", Message.NO_SUCH_CATEGORY);
        }
        return transaction.execute(tx -> {
            var found = lists.of(userId, wanted, of, search, query.descending(), query.pageSize(),
                    (query.page() - 1) * query.pageSize());
            return ListPage.of(found.rows().stream().map(row -> new NotificationResponse((UUID) row[0],
                    (String) row[1], (String) row[2], (String) row[3], (String) row[4], (String) row[5], (UUID) row[6],
                    row[7] != null, row[8] != null, NativePage.moment(row[9]))).toList(), found.total(), query);
        });
    }

    /** Those not yet read and not put away. */
    public long unread(UUID userId) {
        return notifications.unread(userId);
    }

    /** Does one thing to chosen notifications and says how many it changed. Ids not the person's are passed over. */
    public int change(UUID userId, String what, List<UUID> ids) {
        if (ids == null || ids.isEmpty() || ids.size() > MAX_IDS || ids.contains(null)) {
            throw problem("ids", Message.CHOOSE_NOTIFICATIONS);
        }
        var changed = transaction.execute(tx -> switch (what) {
            case "read" -> notifications.markRead(userId, ids);
            case "unread" -> notifications.markUnread(userId, ids);
            case "archive" -> notifications.archive(userId, ids);
            case "restore" -> notifications.restore(userId, ids);
            case "delete" -> notifications.delete(userId, ids);
            default -> throw new IllegalArgumentException("unknown change " + what);
        });
        if (changed > 0) {
            hub.publish(userId);
        }
        return changed;
    }

    public int readAll(UUID userId) {
        var changed = transaction.execute(tx -> notifications.readAll(userId));
        if (changed > 0) {
            hub.publish(userId);
        }
        return changed;
    }

    /** The channels a category's news goes by. With push, what is shown inside the application can also be pushed. */
    private List<String> used(String category) {
        var out = new ArrayList<String>();
        for (var definition : catalogue.all()) {
            if (definition.category().equals(category)) {
                definition.wording().keySet().stream().filter(c -> !out.contains(c)).forEach(out::add);
            }
        }
        if (devices.available() && out.contains(Channel.IN_APP.stored())) {
            out.add(Channel.PUSH.stored());
        }
        var order = Arrays.stream(Channel.values()).map(Channel::stored).toList();
        out.sort((a, b) -> order.indexOf(a) - order.indexOf(b));
        return out;
    }

    /** The choices a person can see: one for each category with news and channel it goes by. */
    public Preferences preferences(UUID userId) {
        var chosen = notifications.choicesOf(userId);
        var person = users.find(userId).orElseThrow(ApiException::unauthorized);
        var hasBrowser = !devices.targets(userId).isEmpty();
        var categories = new ArrayList<Preferences.Category>();
        for (var category : catalogue.categories()) {
            var channels = used(category.key());
            if (channels.isEmpty()) {
                continue;
            }
            categories.add(new Preferences.Category(category.key(), category.label(), category.description(),
                    channels.stream().map(channel -> new Preferences.Choice(channel,
                            Notifier.wanted(category.key(), channel, chosen),
                            Notifier.locked(category.key(), channel),
                            (channel.equals("sms") && (!texts.available() || person.phone() == null))
                                    || (channel.equals("email") && person.email() == null)
                                    || (channel.equals("push") && !hasBrowser))).toList()));
        }
        return new Preferences(categories);
    }

    /** Keeps a person's choices, all of them or none. */
    public void choose(UUID userId, List<Chosen> choices) {
        if (choices == null || choices.isEmpty() || choices.size() > 50) {
            throw problem("changes", Message.SEND_CHOICES);
        }
        for (var choice : choices) {
            // Saying again what is fixed changes nothing and is no mistake.
            var listed = choice != null
                    && catalogue.categories().stream().anyMatch(c -> c.key().equals(choice.category()));
            if (!listed || !used(choice.category()).contains(choice.channel())
                    || (Notifier.locked(choice.category(), choice.channel()) && !choice.enabled())) {
                throw problem("changes", Message.FIXED_CHOICE);
            }
        }
        transaction.executeWithoutResult(tx -> choices.stream()
                .filter(c -> !Notifier.locked(c.category(), c.channel()))
                .forEach(c -> notifications.choose(userId, c.category(), c.channel(), c.enabled())));
    }
}
