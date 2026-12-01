package com.mytechbytes.starterkit.health.controller;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.health.dto.HealthReport;
import com.mytechbytes.starterkit.health.service.HealthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Whether the process runs, and whether it can serve. */
@RestController
class HealthController {

    private final HealthService health;

    HealthController(HealthService health) {
        this.health = health;
    }

    @OpenToAll
    @GetMapping("/healthz")
    HealthReport live() {
        return new HealthReport(HealthReport.OK, null);
    }

    @OpenToAll
    @GetMapping("/readyz")
    ResponseEntity<HealthReport> ready() {
        var report = health.ready();
        var status = report.status().equals(HealthReport.OK) ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(report);
    }
}
