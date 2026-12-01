package com.mytechbytes.starterkit.admin.service;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.admin.dto.AuditFilter;
import com.mytechbytes.starterkit.admin.repository.AdminLists;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.ActivityWords;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.security.service.Device;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Reading the whole audit log, and taking a copy of it. It checks no permission: callers say who may. */
@Service
public class AuditBrowser {

    private static final Logger LOG = LoggerFactory.getLogger(AuditBrowser.class);
    /**
     * How many entries one file holds. A longer stretch is asked for in parts, so that a file never leaves something
     * out without saying so.
     */
    private static final int MOST_EXPORTED = 50_000;
    private static final int AT_A_TIME = 1_000;
    private static final List<String> COLUMNS = List.of("When (UTC)", "Who", "Who (id)", "Action", "Description", "On",
            "On (type)", "On (id)", "Team", "Address", "Device", "Details", "Entry");

    private final AdminLists lists;
    private final AuditRecorder audit;
    private final JsonMapper json;

    private final ActivityWords words;

    AuditBrowser(AdminLists lists, AuditRecorder audit, JsonMapper json, ActivityWords words) {
        this.words = words;
        this.lists = lists;
        this.audit = audit;
        this.json = json;
    }

    /** What an action was, in words; one without words of its own is shown by its name. */
    private String describe(String action) {
        return words.of(action).orElseGet(() -> action.replace(".", ": ").replace('_', ' '));
    }

    private AdminViews.AuditEntryView entry(Object[] row) {
        var agent = (String) row[13];
        var action = (String) row[3];
        Map<String, Object> metadata = json.readValue((String) row[14], new TypeReference<Map<String, Object>>() { });
        return new AdminViews.AuditEntryView((UUID) row[0], action, describe(action), (String) row[5],
                (String) row[9], NativePage.moment(row[1]), (String) row[2], (UUID) row[4], (String) row[7],
                (UUID) row[8], (UUID) row[10], (String) row[11], (String) row[12],
                agent.isEmpty() ? "" : Device.describe(agent).label(), metadata);
    }

    private static AdminViews.Activity activity(AdminViews.AuditEntryView e) {
        return new AdminViews.Activity(e.id(), e.action(), e.description(), e.actor(), e.targetName(), e.at());
    }

    public ListPage<AdminViews.AuditEntryView> entries(AuditFilter filter, ListQuery query) {
        var found = lists.entries(filter, query.descending(), query.pageSize(), (query.page() - 1) * query.pageSize());
        return ListPage.of(found.rows().stream().map(this::entry).toList(), found.total(), query);
    }

    /** The same entries, as activity is shown: what, by whom and to what. */
    public ListPage<AdminViews.Activity> activity(AuditFilter filter, ListQuery query) {
        var found = entries(filter, query);
        return new ListPage<>(found.items().stream().map(AuditBrowser::activity).toList(), found.total(), query.page(),
                query.pageSize());
    }

    /** A copy of the log ready to be written out. */
    public final class Export {

        private final AuditFilter filter;
        private final List<Object[]> first;

        private Export(AuditFilter filter, List<Object[]> first) {
            this.filter = filter;
            this.first = first;
        }

        /** Writes the entries as a file for a spreadsheet. A failure part way can only cut it short, and says so. */
        public void write(OutputStream out) throws IOException {
            var file = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            line(file, COLUMNS);
            var found = first;
            var written = 0;
            while (true) {
                for (var row : found) {
                    var e = entry(row);
                    line(file, List.of(e.at().truncatedTo(ChronoUnit.SECONDS).toString(), cell(e.actor()),
                            text(e.actorId()), e.action(), cell(e.description()), cell(e.targetName()), e.targetType(),
                            text(e.targetId()), cell(e.teamName()), e.ip(), cell(e.device()),
                            cell(json.writeValueAsString(e.metadata())), e.id().toString()));
                }
                file.flush();
                written += found.size();
                if (found.size() < AT_A_TIME) {
                    return;
                }
                try {
                    found = lists.entries(filter, true, AT_A_TIME, written).rows();
                } catch (RuntimeException e) {
                    LOG.error("an export of the audit log was cut short: {}", e.getClass().getSimpleName());
                    line(file, List.of("INCOMPLETE: the file could not be finished after " + written + " entries"));
                    file.flush();
                    return;
                }
            }
        }
    }

    private static String text(UUID id) {
        return id == null ? "" : id.toString();
    }

    /** Keeps a spreadsheet from reading what someone typed, such as a name, as a formula. */
    static String cell(String text) {
        return !text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0 ? "'" + text : text;
    }

    private static void line(Writer file, List<String> cells) {
        try {
            for (var i = 0; i < cells.size(); i++) {
                var value = cells.get(i);
                if (i > 0) {
                    file.write(',');
                }
                if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0
                        || value.indexOf('\r') >= 0 || value.startsWith(" ")) {
                    file.write('"' + value.replace("\"", "\"\"") + '"');
                } else {
                    file.write(value);
                }
            }
            file.write('\n');
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Prepares a copy of what a search finds, newest first. Taking one is itself recorded. {@code asked} says what was
     * asked for, for the record.
     */
    public Export export(AuditFilter filter, String asked) {
        var found = lists.entries(filter, true, AT_A_TIME, 0);
        if (found.total() > MOST_EXPORTED) {
            throw ApiException.invalid(Map.of("from", Message.TOO_MANY_TO_EXPORT), Message.TOO_MANY_TO_EXPORT);
        }
        // Nothing newer than the first entry read: the record about to be made, or any made meanwhile, would move
        // every later page along by one.
        var before = found.rows().isEmpty() ? filter.before()
                : NativePage.moment(found.rows().getFirst()[1]).plus(1, ChronoUnit.MICROS);
        audit.record(new AuditEntry(AuditEntry.Category.ADMIN, "audit.exported", "audit_log", null, null,
                Map.of("entries", found.total(), "filters", asked)));
        var held = new AuditFilter(filter.search(), filter.category(), filter.actorId(), filter.userId(),
                filter.teamId(), filter.from(), before, filter.without());
        return new Export(held, found.rows());
    }
}
