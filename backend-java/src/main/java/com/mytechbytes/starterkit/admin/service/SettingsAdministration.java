package com.mytechbytes.starterkit.admin.service;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.admin.dto.PlatformConfig;
import com.mytechbytes.starterkit.admin.repository.SystemSettingRepository;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.rbac.service.RoleAdministration;
import com.mytechbytes.starterkit.users.dto.ProfileField;
import com.mytechbytes.starterkit.users.service.EmailAddresses;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The installation's settings as administrators see and change them. */
@Service
public class SettingsAdministration {

    private static final int MOST_FIELDS = 20;
    private static final int MOST_OPTIONS = 50;
    private static final Pattern FIELD_KEY = Pattern.compile("[a-z][A-Za-z0-9_]{0,39}");
    private static final List<String> OPTIONAL = List.of("lastName", "email", "company", "jobTitle", "country");
    /** Each stored name, and the name its value has in the form. */
    private static final Map<String, String> STORED = Map.ofEntries(
            Map.entry("workspace_name", "workspaceName"), Map.entry("support_email", "supportEmail"),
            Map.entry("timezone", "timezone"), Map.entry("language", "language"),
            Map.entry("allow_registration", "allowRegistration"),
            Map.entry("require_email_verification", "requireEmailVerification"),
            Map.entry("create_personal_team", "createPersonalTeam"),
            Map.entry("registration_required_fields", "requiredFields"),
            Map.entry("session_timeout_minutes", "sessionTimeoutMinutes"),
            Map.entry("team_direct_add", "teamDirectAdd"),
            Map.entry("default_platform_role_id", "defaultPlatformRoleId"),
            Map.entry("default_team_role_id", "defaultTeamRoleId"),
            Map.entry("team_former_owner_role_id", "formerOwnerRoleId"),
            Map.entry("terms_version", "termsVersion"), Map.entry("privacy_version", "privacyVersion"),
            Map.entry("profile_fields", "profileFields"));

    private final SystemSettingRepository settings;
    private final RoleAdministration roles;
    private final Translator translator;
    private final AuditRecorder audit;
    private final JsonMapper json;
    private final TransactionTemplate transaction;

    SettingsAdministration(SystemSettingRepository settings, RoleAdministration roles, Translator translator,
            AuditRecorder audit, JsonMapper json, TransactionTemplate transaction) {
        this.settings = settings;
        this.roles = roles;
        this.translator = translator;
        this.audit = audit;
        this.json = json;
        this.transaction = transaction;
    }

    private Map<String, JsonNode> stored() {
        var out = new LinkedHashMap<String, JsonNode>();
        STORED.forEach((key, name) -> out.put(name, json.readTree(settings.valueOf(key)
                .orElseThrow(() -> new IllegalStateException("the setting " + key + " is missing")))));
        return out;
    }

    /** Every setting. */
    public PlatformConfig read() {
        return json.convertValue(stored(), PlatformConfig.class);
    }

    private static String line(Map<String, Text> problems, String name, String value, int most, Message wanted) {
        var given = value == null ? "" : value.strip();
        var length = given.codePointCount(0, given.length());
        if (length == 0 || length > most || given.indexOf('\r') >= 0 || given.indexOf('\n') >= 0) {
            problems.put(name, Text.of(wanted));
        }
        return given;
    }

    private static boolean zone(String name) {
        return name != null && ZoneId.getAvailableZoneIds().contains(name);
    }

    /** A role given to people without anyone choosing it must be one that is safe to give so. */
    private void role(Map<String, Text> problems, String name, UUID id, String scope) {
        var found = id == null ? null : roles.find(id).orElse(null);
        if (found == null) {
            problems.put(name, Text.of(Message.CHOOSE_ROLE));
        } else if (!found.scope().equals(scope) || found.locked()) {
            problems.put(name, Text.of(Message.ROLE_GIVEN_THIS_WAY));
        } else if (name.equals("defaultPlatformRoleId")
                && found.permissions().stream().anyMatch(p -> p.startsWith("platform:"))) {
            problems.put(name, Text.of(Message.DEFAULT_ROLE_NO_PLATFORM));
        }
    }

    private List<ProfileField> fields(Map<String, Text> problems, List<ProfileField> given) {
        var fields = given == null ? List.<ProfileField>of() : given;
        if (fields.size() > MOST_FIELDS) {
            problems.put("profileFields", Text.of(Message.TOO_MANY_FIELDS, Map.of("maxProfileFields", MOST_FIELDS)));
        }
        var seen = new java.util.HashSet<String>();
        var out = new ArrayList<ProfileField>();
        for (var i = 0; i < fields.size(); i++) {
            var f = fields.get(i);
            var at = "profileFields." + i + ".";
            var key = f == null || f.key() == null ? "" : f.key();
            if (!FIELD_KEY.matcher(key).matches() || !seen.add(key)) {
                problems.put(at + "key", Text.of(Message.FIELD_KEY));
            }
            var label = line(problems, at + "label", f == null ? "" : f.label(), 60, Message.FIELD_LABEL);
            var type = f == null || f.type() == null ? "" : f.type();
            if (!List.of("text", "number", "date", "select").contains(type)) {
                problems.put(at + "type", Text.of(Message.FIELD_TYPE));
            }
            List<String> options = null;
            if (type.equals("select")) {
                options = new ArrayList<>();
                for (var option : f.options() == null ? List.<String>of() : f.options()) {
                    var choice = option == null ? "" : option.strip();
                    if (choice.isEmpty() || options.contains(choice)) {
                        continue;
                    }
                    if (choice.codePointCount(0, choice.length()) > 80) {
                        problems.put(at + "options", Text.of(Message.CHOICE_LENGTH));
                    }
                    options.add(choice);
                }
                if (options.isEmpty() || options.size() > MOST_OPTIONS) {
                    problems.put(at + "options", Text.of(Message.CHOICE_COUNT, Map.of("maxOptions", MOST_OPTIONS)));
                }
            }
            out.add(new ProfileField(key, label, type, options, f != null && f.required()));
        }
        return out;
    }

    /** What was sent, trimmed; refused with all that is wrong with it. */
    private PlatformConfig checked(PlatformConfig p) {
        var problems = new LinkedHashMap<String, Text>();
        var name = line(problems, "workspaceName", p.workspaceName(), 80, Message.MAX_80_NAME);
        var terms = line(problems, "termsVersion", p.termsVersion(), 20, Message.VERSION_LENGTH);
        var privacy = line(problems, "privacyVersion", p.privacyVersion(), 20, Message.VERSION_LENGTH);
        var support = p.supportEmail() == null ? "" : p.supportEmail().strip();
        if (EmailAddresses.normalize(support).isEmpty()) {
            problems.put("supportEmail", Text.of(Message.ENTER_VALID_EMAIL));
        }
        if (!zone(p.timezone())) {
            problems.put("timezone", Text.of(Message.CHOOSE_TIMEZONE));
        }
        if (p.language() == null || !translator.languages().contains(p.language())) {
            problems.put("language", Text.of(Message.CHOOSE_LANGUAGE));
        }
        if (p.sessionTimeoutMinutes() < 5 || p.sessionTimeoutMinutes() > 1440) {
            problems.put("sessionTimeoutMinutes", Text.of(Message.TIMEOUT_RANGE));
        }
        if (!"known".equals(p.teamDirectAdd()) && !"any".equals(p.teamDirectAdd())) {
            problems.put("teamDirectAdd", Text.of(Message.CHOOSE_DIRECT_ADD));
        }
        var required = new TreeSet<String>();
        for (var field : p.requiredFields() == null ? List.<String>of() : p.requiredFields()) {
            if (field == null || !OPTIONAL.contains(field)) {
                problems.put("requiredFields", Text.of(Message.CHOOSE_REQUIRED_FIELDS));
            } else {
                required.add(field);
            }
        }
        role(problems, "defaultPlatformRoleId", p.defaultPlatformRoleId(), "platform");
        role(problems, "defaultTeamRoleId", p.defaultTeamRoleId(), "team");
        role(problems, "formerOwnerRoleId", p.formerOwnerRoleId(), "team");
        var fields = fields(problems, p.profileFields());
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        return new PlatformConfig(name, support, p.timezone(), p.language(), p.allowRegistration(),
                p.requireEmailVerification(), p.createPersonalTeam(), List.copyOf(required),
                p.sessionTimeoutMinutes(), p.teamDirectAdd(), p.defaultPlatformRoleId(), p.defaultTeamRoleId(),
                p.formerOwnerRoleId(), terms, privacy, fields);
    }

    /** Replaces the settings. What changed is recorded; accounts and roles already given stay as they are. */
    public PlatformConfig save(PlatformConfig next) {
        var by = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        return transaction.execute(status -> {
            var checked = checked(next);
            var before = stored();
            var changed = new TreeSet<String>();
            STORED.forEach((key, name) -> {
                JsonNode now = json.valueToTree(checked).path(name);
                if (!now.equals(before.get(name))) {
                    changed.add(key);
                    settings.set(key, json.writeValueAsString(now), by);
                }
            });
            if (!changed.isEmpty()) {
                audit.record(new AuditEntry(AuditEntry.Category.ADMIN, "settings.changed", "settings", null, null,
                        Map.of("changed", List.copyOf(changed))));
            }
            return checked;
        });
    }
}
