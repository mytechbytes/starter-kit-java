package com.mytechbytes.starterkit.maintenance;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.mytechbytes.starterkit.audit.service.RecordedActions;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import org.springframework.stereotype.Component;

/** Maintenance mode. */
@Component
class MaintenanceModule implements InstalledModule, RecordedActions {

    @Override
    public String name() {
        return "maintenance";
    }

    @Override
    public Optional<String> permissionGroup() {
        return Optional.of("Maintenance");
    }

    @Override
    public Set<String> forAnyone() {
        return Set.of("/api/v1/maintenance");
    }

    @Override
    public Map<String, String> said() {
        return Map.of("maintenance.started", "switched maintenance mode on",
                "maintenance.ended", "switched maintenance mode off",
                "maintenance.notice_changed", "changed the maintenance notice");
    }
}
