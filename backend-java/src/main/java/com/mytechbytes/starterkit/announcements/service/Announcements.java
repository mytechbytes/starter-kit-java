package com.mytechbytes.starterkit.announcements.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.mytechbytes.starterkit.announcements.dto.AnnouncementViews;
import com.mytechbytes.starterkit.announcements.entity.Announcement;
import com.mytechbytes.starterkit.announcements.repository.AnnouncementRepository;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.NativePage;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.rbac.service.RoleAdministration;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.translations.service.Translations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Messages from administrators to everyone, or to those with one role, shown inside the application between two moments
 * until each reader puts them away. Nothing is sent: they are read where they are.
 */
@Service
@Transactional
public class Announcements {

    private static final int MAX_TITLE = 120;
    private static final int MAX_BODY = 1000;
    /** How many a reader is shown at once, the newest first. */
    private static final int MOST_SHOWN = 5;
    /** The language every announcement has. */
    private static final String SOURCE = "en";

    private final AnnouncementRepository announcements;
    private final RoleService roles;
    private final RoleAdministration definitions;
    private final Translations languages;
    private final AuditRecorder audit;
    private final JsonMapper json;
    private final Clock clock;

    Announcements(AnnouncementRepository announcements, RoleService roles, RoleAdministration definitions,
            Translations languages, AuditRecorder audit, JsonMapper json, Clock clock) {
        this.announcements = announcements;
        this.roles = roles;
        this.definitions = definitions;
        this.languages = languages;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    private static Map<String, AnnouncementViews.Words> words(Map<String, Map<String, String>> stored) {
        var out = new TreeMap<String, AnnouncementViews.Words>();
        stored.forEach((language, said) -> out.put(language,
                new AnnouncementViews.Words(said.get("title"), said.get("body"))));
        return out;
    }

    @Transactional(readOnly = true)
    public ListPage<AnnouncementViews.Written> page(ListQuery query) {
        var items = announcements.page(query.pageSize(), (long) (query.page() - 1) * query.pageSize()).stream()
                .map(row -> {
                    Map<String, Map<String, String>> texts = json.readValue((String) row[3],
                            new TypeReference<Map<String, Map<String, String>>>() { });
                    return new AnnouncementViews.Written((UUID) row[0], (String) row[1], NativePage.moment(row[2]),
                            words(texts), (UUID) row[4], (String) row[5], NativePage.moment(row[6]), (String) row[7],
                            NativePage.moment(row[8]));
                }).toList();
        return ListPage.of(items, announcements.count(), query);
    }

    private List<Announcement> current(UUID userId, int most) {
        // An account without a role is shown only what is for everyone.
        var role = roles.platformRole(userId).map(held -> held.id()).orElse(new UUID(0, 0));
        return announcements.current(userId, role, clock.instant(), most);
    }

    /** What the person is to be shown now. */
    @Transactional(readOnly = true)
    public List<AnnouncementViews.Shown> mine(UUID userId) {
        return current(userId, MOST_SHOWN).stream()
                .map(a -> new AnnouncementViews.Shown(a.id(), a.level(), a.startsAt(), words(a.texts()))).toList();
    }

    /** Puts away one the person is being shown. One that is not for them is as good as not there. */
    public void dismiss(UUID userId, UUID id) {
        if (current(userId, 1000).stream().noneMatch(a -> a.id().equals(id))) {
            throw ApiException.notFound();
        }
        announcements.dismiss(id, userId);
    }

    private static String oneLine(String text) {
        return text == null ? "" : String.join(" ", text.strip().split("\\s+"));
    }

    private Map<String, Map<String, String>> checked(AnnouncementViews.Draft draft, Instant starts,
            Map<String, Text> problems) {
        if (!"info".equals(draft.level()) && !"warning".equals(draft.level())) {
            problems.put("level", Text.of(AnnouncementSentence.CHOOSE_LEVEL));
        }
        if (draft.roleId() != null && definitions.find(draft.roleId())
                .filter(role -> role.scope().equals("platform")).isEmpty()) {
            problems.put("roleId", Text.of(Message.CHOOSE_FROM_LIST));
        }
        var texts = new TreeMap<String, Map<String, String>>();
        new TreeMap<>(draft.texts() == null ? Map.<String, AnnouncementViews.Words>of() : draft.texts())
                .forEach((language, said) -> {
                    var title = oneLine(said == null ? null : said.title());
                    var body = said == null || said.body() == null ? "" : said.body().strip();
                    if (title.isEmpty() && body.isEmpty() && !language.equals(SOURCE)) {
                        return;
                    }
                    if (!languages.known(language)) {
                        problems.put("texts", Text.of(Message.NO_SUCH_LANGUAGE));
                        return;
                    }
                    texts.put(language, Map.of("title", title, "body", body));
                });
        texts.putIfAbsent(SOURCE, Map.of("title", "", "body", ""));
        texts.forEach((language, said) -> {
            var title = said.get("title").codePointCount(0, said.get("title").length());
            var body = said.get("body").codePointCount(0, said.get("body").length());
            if (title == 0 || title > MAX_TITLE) {
                problems.put("texts." + language + ".title", Text.of(AnnouncementSentence.TITLE));
            }
            if (body == 0 || body > MAX_BODY) {
                problems.put("texts." + language + ".body", Text.of(AnnouncementSentence.BODY));
            }
        });
        if (draft.endsAt() != null && !draft.endsAt().isAfter(starts)) {
            problems.put("endsAt", Text.of(AnnouncementSentence.END_AFTER_START));
        }
        return texts;
    }

    private void record(String action, Announcement a) {
        audit.record(new AuditEntry(AuditEntry.Category.ADMIN, action, "announcement", a.id(), null,
                Map.of("title", a.texts().get(SOURCE).get("title"))));
    }

    private void write(Announcement a, AnnouncementViews.Draft draft, Instant starts, boolean isNew) {
        var problems = new LinkedHashMap<String, Text>();
        var texts = checked(draft, starts, problems);
        if (problems.isEmpty() && isNew && draft.endsAt() != null && !draft.endsAt().isAfter(clock.instant())) {
            problems.put("endsAt", Text.of(Message.TIME_TO_COME));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        a.write(draft.level(), draft.roleId(), starts, draft.endsAt(), texts);
        announcements.saveAndFlush(a);
    }

    /** Makes a new announcement. */
    public void publish(AnnouncementViews.Draft draft) {
        var by = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        var a = new Announcement(Ids.next(), by);
        write(a, draft, draft.startsAt() != null ? draft.startsAt() : clock.instant(), true);
        record("announcement.published", a);
    }

    /** Rewrites an announcement. Those who put it away do not see it again: publish a new one for news. */
    public void change(UUID id, AnnouncementViews.Draft draft) {
        var a = announcements.findById(id).orElseThrow(ApiException::notFound);
        write(a, draft, draft.startsAt() != null ? draft.startsAt() : a.startsAt(), false);
        record("announcement.changed", a);
    }

    public void remove(UUID id) {
        var a = announcements.findById(id).orElseThrow(ApiException::notFound);
        announcements.delete(a);
        record("announcement.removed", a);
    }
}
