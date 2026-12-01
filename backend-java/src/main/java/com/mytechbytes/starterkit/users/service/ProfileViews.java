package com.mytechbytes.starterkit.users.service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.service.ActivityWords;
import com.mytechbytes.starterkit.audit.service.AuditReader;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.users.dto.ProfileResponse;
import com.mytechbytes.starterkit.users.dto.UserResponse;
import org.springframework.stereotype.Service;

/** One's own account as the screens show it, what one has done, and a copy of one's data. */
@Service
public class ProfileViews {

    /** Something a person did. */
    public record Activity(UUID id, String actor, String action, Instant at) {
    }

    private final UserService users;
    private final ProfileService profiles;
    private final RoleService roles;
    private final AuditReader audit;
    private final List<PersonalData> parts;
    private final ActivityWords words;

    ProfileViews(UserService users, ProfileService profiles, RoleService roles, AuditReader audit,
            List<PersonalData> parts, ActivityWords words) {
        this.words = words;
        this.users = users;
        this.profiles = profiles;
        this.roles = roles;
        this.audit = audit;
        this.parts = parts;
    }

    public ProfileResponse of(UUID userId) {
        var account = users.find(userId).orElseThrow(ApiException::notFound);
        var role = roles.platformRole(userId);
        var profile = profiles.profile(userId);
        var fields = profiles.fields();
        // Values of fields the installation no longer asks for are kept, and not shown.
        var custom = new LinkedHashMap<String, String>();
        for (var field : fields) {
            var value = profile.custom().get(field.key());
            if (value != null) {
                custom.put(field.key(), value);
            }
        }
        return new ProfileResponse(
                UserResponse.of(account, role.map(r -> r.id()).orElse(null), role.map(r -> r.name()).orElse("")),
                profile.firstName(), profile.lastName(), profile.company(), profile.timezone(), profile.language(),
                profile.country(), profile.address(), profile.city(), profile.postcode(),
                profile.dateOfBirth() == null ? null : profile.dateOfBirth().toString(), custom, fields,
                ProfileService.completion(account, profile, fields));
    }

    /** The newest things a person did. */
    public List<Activity> activity(UUID userId) {
        var name = users.find(userId).orElseThrow(ApiException::notFound).displayName();
        return audit.doneBy(userId, 100).stream()
                .flatMap(item -> words.of(item.action())
                        .map(said -> new Activity(item.id(), name, said, item.at())).stream())
                .toList();
    }

    public Map<String, Object> export(UUID userId, Instant now) {
        var data = new LinkedHashMap<String, Object>();
        data.put("exportedAt", now);
        data.put("profile", of(userId));
        parts.forEach(part -> data.put(part.section(), part.of(userId)));
        return data;
    }
}
