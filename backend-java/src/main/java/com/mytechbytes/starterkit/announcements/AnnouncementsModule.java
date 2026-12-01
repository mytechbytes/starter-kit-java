package com.mytechbytes.starterkit.announcements;

import java.util.Map;
import java.util.Optional;

import com.mytechbytes.starterkit.audit.service.RecordedActions;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import org.springframework.stereotype.Component;

/** Notices to everyone, or to those with a role. */
@Component
class AnnouncementsModule implements InstalledModule, RecordedActions {

    @Override
    public String name() {
        return "announcements";
    }

    @Override
    public Optional<String> permissionGroup() {
        return Optional.of("Announcements");
    }

    @Override
    public Map<String, String> said() {
        return Map.of("announcement.published", "published an announcement",
                "announcement.changed", "changed an announcement",
                "announcement.removed", "removed an announcement");
    }
}
