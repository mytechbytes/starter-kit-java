package com.mytechbytes.starterkit.translations.controller;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.web.MaxBody;
import com.mytechbytes.starterkit.translations.dto.Views;
import com.mytechbytes.starterkit.translations.service.Translations;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1")
class TranslationController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String READ = "platform:translations.translation.read";
    private static final String UPDATE = "platform:translations.translation.update";

    record NewLanguage(String code, String name, String nativeName) {
    }

    record LanguageChange(String name, String nativeName, boolean enabled) {
    }

    record Languages(List<Views.Language> items) {
    }

    /** The wording a language has, in the form import takes. */
    record Bulk(String platform, String language, Map<String, String> messages) {
    }

    record One(String platform, String language, String key, String value) {
    }

    record Reset(String platform, String language, String key) {
    }

    record Imported(int imported) {
    }

    private final Translations translations;
    private final JsonMapper json;

    TranslationController(Translations translations, JsonMapper json) {
        this.translations = translations;
        this.json = json;
    }

    // A sign-in screen is worded too.
    @OpenToAll
    @GetMapping("/i18n/languages")
    Views.OfferedLanguages offered() {
        return translations.offered();
    }

    /**
     * A program's wording. It may be kept, and asked after with If-None-Match: the answer is 304 while nothing has
     * changed.
     */
    @OpenToAll
    @GetMapping("/i18n/{platform}/{language}")
    ResponseEntity<byte[]> messages(@PathVariable String platform, @PathVariable String language,
            @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String known) {
        var body = json.writeValueAsBytes(translations.messages(platform, language));
        String tag;
        try {
            var sum = MessageDigest.getInstance("SHA-256").digest(body);
            tag = "\"" + HexFormat.of().formatHex(sum, 0, 16) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        var unchanged = known != null && known.contains(tag);
        // Kept by whoever asked, but asked after each time, so that a change shows at once.
        var answer = ResponseEntity.status(unchanged ? HttpStatus.NOT_MODIFIED : HttpStatus.OK)
                .header(HttpHeaders.ETAG, tag).cacheControl(CacheControl.noCache());
        return unchanged ? answer.build() : answer.contentType(MediaType.APPLICATION_JSON).body(body);
    }

    @RequiresPermission(READ)
    @GetMapping("/admin/i18n/languages")
    Languages languages() {
        return new Languages(translations.administered());
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/admin/i18n/languages", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void add(@RequestBody NewLanguage in) {
        translations.addLanguage(in.code(), in.name(), in.nativeName());
    }

    @RequiresPermission(UPDATE)
    @PatchMapping(path = "/admin/i18n/languages/{code}", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void change(@PathVariable String code, @RequestBody LanguageChange in) {
        translations.changeLanguage(code, in.name(), in.nativeName(), in.enabled());
    }

    private List<Views.Row> filtered(String platform, String language, String state, String q) {
        var rows = translations.rows(platform, language == null ? "" : language);
        if (state != null && !state.isEmpty()
                && !List.of("shipped", "changed", "added", "missing").contains(state)) {
            throw ApiException.invalid(Map.of("state", Message.CHOOSE_OPTION), Message.CHOOSE_OPTION);
        }
        var words = Search.of(q).toLowerCase(Locale.ROOT);
        return rows.stream()
                .filter(row -> state == null || state.isEmpty() || row.state().equals(state))
                .filter(row -> words.isEmpty() || row.key().toLowerCase(Locale.ROOT).contains(words)
                        || row.english().toLowerCase(Locale.ROOT).contains(words)
                        || row.value().toLowerCase(Locale.ROOT).contains(words))
                .toList();
    }

    @RequiresPermission(READ)
    @GetMapping("/admin/i18n/translations")
    ListPage<Views.Row> rows(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String platform, @RequestParam(required = false) String language,
            @RequestParam(required = false) String state, @RequestParam(required = false) String q) {
        var query = ListQuery.of(page, pageSize, sort, "key");
        var found = filtered(platform, language, state, q);
        var ordered = query.descending() ? found.reversed() : found;
        var from = (int) Math.min((long) (query.page() - 1) * query.pageSize(), ordered.size());
        var to = Math.min(from + query.pageSize(), ordered.size());
        return ListPage.of(ordered.subList(from, to), ordered.size(), query);
    }

    @RequiresPermission(READ)
    @GetMapping("/admin/i18n/translations/export")
    Bulk export(@RequestParam(required = false) String platform, @RequestParam(required = false) String language,
            @RequestParam(required = false) String state, @RequestParam(required = false) String q) {
        var messages = new LinkedHashMap<String, String>();
        filtered(platform, language, state, q).stream().filter(row -> !row.value().isEmpty())
                .forEach(row -> messages.put(row.key(), row.value()));
        return new Bulk(platform, language, messages);
    }

    @RequiresPermission(UPDATE)
    @PutMapping(path = "/admin/i18n/translations", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void set(@RequestBody One in) {
        translations.set(in.platform(), in.language(), in.key(), in.value());
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/admin/i18n/translations/reset", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@RequestBody Reset in) {
        translations.reset(in.platform(), in.language(), in.key());
    }

    // An import is far larger than other requests.
    @RequiresPermission(UPDATE)
    @MaxBody(4 << 20)
    @PostMapping(path = "/admin/i18n/translations/import", consumes = JSON)
    Imported importAll(@RequestBody Bulk in) {
        return new Imported(translations.importAll(in.platform(), in.language(), in.messages()));
    }
}
