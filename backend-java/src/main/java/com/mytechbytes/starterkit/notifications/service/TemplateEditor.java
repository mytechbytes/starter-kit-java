package com.mytechbytes.starterkit.notifications.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.notifications.dto.Template;
import com.mytechbytes.starterkit.notifications.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** The wording administrators put in place of the built-in one. */
@Service
public class TemplateEditor {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*\\.([A-Za-z][A-Za-z0-9]*)\\s*}}");

    private final Catalogue catalogue;
    private final NotificationRepository stored;
    private final PlatformSettings platform;
    private final Translator translator;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;

    TemplateEditor(Catalogue catalogue, NotificationRepository stored, PlatformSettings platform,
            Translator translator, AuditRecorder audit, TransactionTemplate transaction) {
        this.catalogue = catalogue;
        this.stored = stored;
        this.platform = platform;
        this.translator = translator;
        this.audit = audit;
        this.transaction = transaction;
    }

    private String language(String asked) {
        if (asked == null || asked.isEmpty()) {
            return Templates.SOURCE;
        }
        if (!translator.languages().contains(asked)) {
            throw ApiException.invalid(Map.of("language", Message.CHOOSE_LANGUAGE), Message.CHOOSE_LANGUAGE);
        }
        return asked;
    }

    private Catalogue.Definition named(String event, String channel) {
        return catalogue.find(event).filter(d -> d.wording().containsKey(channel))
                .orElseThrow(ApiException::notFound);
    }

    /** {@code changed} is a row of subject, body and when; null for the built-in wording. */
    private Template template(Catalogue.Definition definition, String channel, String language, Object[] changed,
            String app) {
        var wordings = definition.wording().get(channel);
        // A language without wording of its own is written from the English.
        var built = wordings.getOrDefault(language, wordings.get(Templates.SOURCE));
        var variables = new ArrayList<Template.Variable>();
        var examples = new java.util.TreeMap<>(definition.variables());
        examples.put("App", app);
        examples.forEach((name, example) -> variables.add(new Template.Variable(name, example)));
        return new Template(language, definition.event(), channel, definition.category(), definition.name(),
                changed == null ? built.subject() : (String) changed[0],
                changed == null ? built.body() : (String) changed[1], changed != null,
                changed == null ? null : NativePage.moment(changed[2]),
                new Template.Wording(built.subject(), built.body()), variables,
                channel.equals("in_app") ? List.of() : definition.keep());
    }

    public List<Template> list(String asked) {
        var language = language(asked);
        var app = platform.workspaceName();
        var changed = new LinkedHashMap<String, Object[]>();
        for (var row : stored.templatesIn(language)) {
            changed.put(row[0] + "/" + row[1], new Object[] {row[2], row[3], row[4]});
        }
        var out = new ArrayList<Template>();
        for (var definition : catalogue.all()) {
            for (var channel : definition.wording().keySet()) {
                out.add(template(definition, channel, language, changed.get(definition.event() + "/" + channel), app));
            }
        }
        return out;
    }

    private Template one(Catalogue.Definition definition, String channel, String language) {
        var row = stored.templatesIn(language).stream()
                .filter(r -> r[0].equals(definition.event()) && r[1].equals(channel)).findFirst()
                .map(r -> new Object[] {r[2], r[3], r[4]}).orElse(null);
        return template(definition, channel, language, row, platform.workspaceName());
    }

    private static int length(String text) {
        return text.codePointCount(0, text.length());
    }

    /**
     * Trims wording someone wrote and says what is wrong with it. Only plain placeholders are allowed: a template
     * language is more than anyone needs to word a message, and more than should run on a server.
     */
    private static Template.Wording check(Catalogue.Definition definition, String channel, String givenSubject,
            String givenBody) {
        var subject = givenSubject == null ? "" : givenSubject.strip();
        var body = givenBody == null ? "" : givenBody.replace("\r\n", "\n").strip();
        var limits = switch (channel) {
            case "in_app" -> new int[] {150, 500};
            case "email" -> new int[] {200, 5000};
            default -> new int[] {0, 480};
        };
        var problems = new LinkedHashMap<String, Text>();
        var text = channel.equals("sms");
        if (text && !subject.isEmpty()) {
            problems.put("subject", Text.of(Message.TEXT_HAS_NO_SUBJECT));
        } else if (!text && subject.isEmpty()) {
            problems.put("subject", Text.of(Message.ENTER_SUBJECT));
        } else if (!text && length(subject) > limits[0]) {
            problems.put("subject", Text.of(Message.AT_MOST, Map.of("most", limits[0])));
        } else if (subject.contains("\n") || subject.contains("\r")) {
            problems.put("subject", Text.of(Message.ONE_LINE));
        }
        if (body.isEmpty()) {
            problems.put("body", Text.of(Message.ENTER_MESSAGE));
        } else if (length(body) > limits[1]) {
            problems.put("body", Text.of(Message.AT_MOST, Map.of("most", limits[1])));
        }
        for (var part : List.of(Map.entry("subject", subject), Map.entry("body", body))) {
            var name = part.getKey();
            var matcher = PLACEHOLDER.matcher(part.getValue());
            var used = new ArrayList<String>();
            while (matcher.find()) {
                used.add(matcher.group(1));
            }
            if (PLACEHOLDER.matcher(part.getValue()).replaceAll("").contains("{{")) {
                problems.put(name, Text.of(Message.PLAIN_PLACEHOLDERS));
                continue;
            }
            for (var variable : used) {
                if (!variable.equals("App") && !definition.variables().containsKey(variable)) {
                    problems.put(name, Text.of(Message.NO_SUCH_VARIABLE, Map.of("v", variable)));
                }
            }
            if (name.equals("body") && !channel.equals("in_app") && !problems.containsKey(name)) {
                for (var needed : definition.keep()) {
                    if (!used.contains(needed)) {
                        problems.put(name, Text.of(Message.KEEP_VARIABLE, Map.of("needed", needed)));
                    }
                }
            }
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        return new Template.Wording(subject, body);
    }

    private void record(String action, String event, String channel, String language) {
        audit.record(new AuditEntry(AuditEntry.Category.ADMIN, action, "notification_template", null, null,
                Map.of("event", event, "channel", channel, "language", language)));
    }

    public Template save(UUID by, String event, String channel, String asked, String subject, String body) {
        var definition = named(event, channel);
        var wording = check(definition, channel, subject, body);
        var language = language(asked);
        return transaction.execute(status -> {
            stored.saveTemplate(event, channel, language, wording.subject(), wording.body(), by);
            record("notification.template_changed", event, channel, language);
            return one(definition, channel, language);
        });
    }

    /** Goes back to the built-in wording. */
    public Template reset(String event, String channel, String asked) {
        var definition = named(event, channel);
        var language = language(asked);
        return transaction.execute(status -> {
            if (stored.deleteTemplate(event, channel, language) > 0) {
                record("notification.template_reset", event, channel, language);
            }
            return one(definition, channel, language);
        });
    }

    /** Wording filled with the examples of its variables. */
    public Template.Wording preview(String event, String channel, String subject, String body) {
        var definition = named(event, channel);
        var wording = check(definition, channel, subject, body);
        var data = new java.util.HashMap<>(definition.variables());
        data.put("App", platform.workspaceName());
        var filled = Templates.fill(new Catalogue.Wording(wording.subject(), wording.body()), data);
        return new Template.Wording(filled.subject(), filled.body());
    }
}
