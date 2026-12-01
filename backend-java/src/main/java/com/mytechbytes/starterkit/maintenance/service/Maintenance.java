package com.mytechbytes.starterkit.maintenance.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.changes.ChangeNotices;
import com.mytechbytes.starterkit.common.changes.Held;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.maintenance.dto.MaintenanceViews;
import com.mytechbytes.starterkit.maintenance.entity.MaintenanceSwitch;
import com.mytechbytes.starterkit.maintenance.repository.MaintenanceRepository;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.translations.service.Translations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The switch that stops changes while the application is worked on. While it is on, everyone is told, and the server
 * refuses to change anything except for those allowed to keep working. Looking, signing in and signing out go on.
 */
@Service
public class Maintenance {

    private static final String BYPASS = "platform:maintenance.mode.bypass";
    private static final int MOST = 500;
    private static final String TOPIC = "maintenance";

    private record State(boolean enabled, Map<String, String> messages, Instant expectedEnd, Instant startedAt) {
    }

    private final MaintenanceRepository repository;
    private final Translations languages;
    private final RoleService roles;
    private final AuditRecorder audit;
    private final ChangeNotices notices;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final Held<State> held;

    Maintenance(MaintenanceRepository repository, Translations languages, RoleService roles, AuditRecorder audit,
            ChangeNotices notices, TransactionTemplate transaction, Clock clock) {
        this.repository = repository;
        this.languages = languages;
        this.roles = roles;
        this.audit = audit;
        this.notices = notices;
        this.transaction = transaction;
        this.clock = clock;
        this.held = new Held<>(this::read, clock);
        notices.on(TOPIC, held::forget);
    }

    private static State of(MaintenanceSwitch row) {
        return new State(row.enabled(), new TreeMap<>(row.messages()), row.expectedEnd(), row.startedAt());
    }

    /** A switch that was never used is off. */
    private State read() {
        return repository.findById(true).map(Maintenance::of).orElse(new State(false, Map.of(), null, null));
    }

    /** What anyone is told. While it is off, what is being prepared is nobody's business. */
    public MaintenanceViews.Public current() {
        var state = held.get();
        return state.enabled() ? new MaintenanceViews.Public(true, state.messages(), state.expectedEnd())
                : new MaintenanceViews.Public(false, Map.of(), null);
    }

    public MaintenanceViews.Detail detail() {
        var state = held.get();
        var last = repository.lastChange();
        return new MaintenanceViews.Detail(state.enabled(), state.messages(), state.expectedEnd(), state.startedAt(),
                last.isEmpty() ? null : NativePage.moment(last.getFirst()[0]),
                last.isEmpty() ? "" : (String) last.getFirst()[1]);
    }

    /** Refuses a change while maintenance mode is on, unless the caller may keep working. */
    public void check() {
        if (!held.get().enabled()) {
            return;
        }
        var caller = Principal.current().filter(who -> who.viewer() == null);
        if (caller.isPresent() && roles.platformPermissions(caller.get().userId()).contains(BYPASS)) {
            return;
        }
        throw ApiException.of(ErrorCode.MAINTENANCE, MaintenanceSentence.BEING_MAINTAINED);
    }

    private Map<String, String> checked(Map<String, String> given, Map<String, Text> problems) {
        var messages = new TreeMap<String, String>();
        new TreeMap<>(given == null ? Map.<String, String>of() : given).forEach((language, words) -> {
            var text = words == null ? "" : words.strip();
            if (text.isEmpty()) {
                return;
            }
            if (!languages.known(language)) {
                problems.put("messages", Text.of(Message.NO_SUCH_LANGUAGE));
            } else if (text.codePointCount(0, text.length()) > MOST) {
                problems.put("messages." + language, Text.of(Message.AT_MOST, Map.of("most", MOST)));
            }
            messages.put(language, text);
        });
        return messages;
    }

    /** Switches maintenance mode, or changes what it says. */
    public void set(MaintenanceViews.Change change) {
        var by = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        try {
            transaction.executeWithoutResult(status -> {
                repository.lock();
                var row = repository.findById(true).orElseGet(MaintenanceSwitch::new);
                var was = repository.findById(true).map(Maintenance::of)
                        .orElse(new State(false, Map.of(), null, null));
                var now = clock.instant();
                var end = change.enabled() ? change.expectedEnd() : null;
                // A time that has passed since it was set may be sent back unchanged: it is then dropped.
                if (end != null && end.equals(was.expectedEnd()) && !end.isAfter(now)) {
                    end = null;
                }
                var problems = new LinkedHashMap<String, Text>();
                var messages = checked(change.messages(), problems);
                if (end != null && !end.isAfter(now)) {
                    problems.put("expectedEnd", Text.of(Message.TIME_TO_COME));
                }
                if (!problems.isEmpty()) {
                    throw ApiException.invalidInputs(problems);
                }
                var switched = change.enabled() != was.enabled();
                if (!switched && Objects.equals(end, was.expectedEnd()) && messages.equals(was.messages())) {
                    return;
                }
                var since = !change.enabled() ? null : was.enabled() ? was.startedAt() : now;
                row.set(change.enabled(), messages, end, since, by, now);
                repository.saveAndFlush(row);
                var action = !switched ? "maintenance.notice_changed"
                        : change.enabled() ? "maintenance.started" : "maintenance.ended";
                audit.record(new AuditEntry(AuditEntry.Category.ADMIN, action, "maintenance", null, null, Map.of()));
            });
        } finally {
            held.forget();
            notices.say(TOPIC);
        }
    }
}
