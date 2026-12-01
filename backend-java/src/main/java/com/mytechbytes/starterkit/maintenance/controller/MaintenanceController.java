package com.mytechbytes.starterkit.maintenance.controller;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.maintenance.dto.MaintenanceViews;
import com.mytechbytes.starterkit.maintenance.service.Maintenance;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MaintenanceController {

    private static final String UPDATE = "platform:maintenance.mode.update";

    private final Maintenance maintenance;

    MaintenanceController(Maintenance maintenance) {
        this.maintenance = maintenance;
    }

    // The sign-in screen shows the notice too.
    @OpenToAll
    @GetMapping("/api/v1/maintenance")
    ResponseEntity<MaintenanceViews.Public> state() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(maintenance.current());
    }

    @RequiresPermission(UPDATE)
    @GetMapping("/api/v1/admin/maintenance")
    MaintenanceViews.Detail show() {
        return maintenance.detail();
    }

    @RequiresPermission(UPDATE)
    @PutMapping(path = "/api/v1/admin/maintenance", consumes = MediaType.APPLICATION_JSON_VALUE)
    MaintenanceViews.Detail set(@RequestBody MaintenanceViews.Change in) {
        maintenance.set(in);
        return maintenance.detail();
    }
}
