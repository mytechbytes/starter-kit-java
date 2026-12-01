package com.mytechbytes.starterkit.admin.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.repository.SystemSettingRepository;
import com.mytechbytes.starterkit.rbac.service.RoleSettings;
import com.mytechbytes.starterkit.users.dto.ProfileField;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The installation's choices, read from the database each time, so that a change counts at once. */
@Service
@Transactional(readOnly = true)
public class PlatformSettings implements RoleSettings {

    private final SystemSettingRepository settings;
    private final JsonMapper json;

    PlatformSettings(SystemSettingRepository settings, JsonMapper json) {
        this.settings = settings;
        this.json = json;
    }

    private <T> T read(String key, TypeReference<T> type) {
        var value = settings.valueOf(key)
                .orElseThrow(() -> new IllegalStateException("the setting " + key + " is missing"));
        return json.readValue(value, type);
    }

    private String words(String key) {
        return read(key, new TypeReference<String>() { });
    }

    private boolean choice(String key) {
        return read(key, new TypeReference<Boolean>() { });
    }

    private UUID id(String key) {
        return UUID.fromString(words(key));
    }

    public boolean allowRegistration() {
        return choice("allow_registration");
    }

    public boolean requireEmailVerification() {
        return choice("require_email_verification");
    }

    public boolean createPersonalTeam() {
        return choice("create_personal_team");
    }

    public List<String> registrationRequiredFields() {
        return read("registration_required_fields", new TypeReference<List<String>>() { });
    }

    /** The further profile fields this installation asks for. */
    public List<ProfileField> profileFields() {
        return read("profile_fields", new TypeReference<List<ProfileField>>() { });
    }

    @Override
    public java.util.Set<UUID> referencedRoles() {
        return java.util.Set.copyOf(java.util.List.of(defaultPlatformRole(), defaultTeamRole(), formerOwnerRole(),
                teamOwnerRole()));
    }

    @Override
    public UUID defaultPlatformRole() {
        return id("default_platform_role_id");
    }

    /** The role offered to a new member of a team that has not chosen one. */
    public UUID defaultTeamRole() {
        return id("default_team_role_id");
    }

    /** What an owner holds after handing a team to someone else. */
    public UUID formerOwnerRole() {
        return id("team_former_owner_role_id");
    }

    /** Whether a team may add anyone with an account without inviting them, not only people it already knows. */
    public boolean addsAnyone() {
        return "any".equals(words("team_direct_add"));
    }

    public UUID teamOwnerRole() {
        return id("team_owner_role_id");
    }

    public String termsVersion() {
        return words("terms_version");
    }

    public String privacyVersion() {
        return words("privacy_version");
    }

    /** A setting another module keeps here, as it is stored, in JSON. */
    public String raw(String key) {
        return settings.valueOf(key).orElseThrow(() -> new IllegalStateException("the setting " + key + " is missing"));
    }

    /** Changes such a setting. The caller records what was done. */
    @Transactional
    public void put(String key, String value, UUID by) {
        settings.set(key, value, by);
    }

    public String workspaceName() {
        return words("workspace_name");
    }

    public String timezone() {
        return words("timezone");
    }

    public String language() {
        return words("language");
    }

    /** How long someone who did not ask to be remembered may leave the application unused; zero for no limit. */
    public Duration sessionTimeout() {
        return Duration.ofMinutes(read("session_timeout_minutes", new TypeReference<Integer>() { }));
    }
}
