package com.mytechbytes.starterkit.admin.controller;

import java.util.stream.Stream;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.dto.AdminViews;
import com.mytechbytes.starterkit.admin.dto.AuditFilter;
import com.mytechbytes.starterkit.admin.dto.Dashboard;
import com.mytechbytes.starterkit.admin.dto.PlatformConfig;
import com.mytechbytes.starterkit.admin.service.AuditBrowser;
import com.mytechbytes.starterkit.admin.service.DashboardService;
import com.mytechbytes.starterkit.admin.service.Directory;
import com.mytechbytes.starterkit.admin.service.SettingsAdministration;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.rbac.service.RoleAdministration;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The dashboard, the audit log, what was sent, who holds a role, and the settings. */
@RestController
@RequestMapping("/api/v1/admin")
class AdminReportController {

    private final DashboardService dashboard;
    private final AuditBrowser audit;
    private final Directory directory;
    private final RoleAdministration roles;
    private final SettingsAdministration settings;
    private final Clock clock;

    private final String[] categories;
    AdminReportController(DashboardService dashboard, AuditBrowser audit, Directory directory,
            RoleAdministration roles, SettingsAdministration settings, Clock clock, List<InstalledModule> modules) {
        this.categories = Stream.concat(Stream.of("security", "account", "team", "admin"),
                modules.stream().flatMap(module -> module.auditCategories().stream())).toArray(String[]::new);
        this.dashboard = dashboard;
        this.audit = audit;
        this.directory = directory;
        this.roles = roles;
        this.settings = settings;
        this.clock = clock;
    }

    @RequiresPermission("platform:dashboard.dashboard.read")
    @GetMapping("/dashboard")
    Dashboard dashboard(@RequestParam(required = false) String range) {
        var asked = Filters.oneOf("range", range, "7d", "30d", "90d");
        return dashboard.overview(asked == null ? 30 : Integer.parseInt(asked.substring(0, asked.length() - 1)));
    }

    private static Instant day(String name, String value, int after) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            var day = LocalDate.parse(value);
            if (day.getYear() >= 1 && day.getYear() <= 9999) {
                return day.plusDays(after).atStartOfDay(ZoneOffset.UTC).toInstant();
            }
        } catch (DateTimeParseException e) {
            // said below
        }
        throw ApiException.invalid(Map.of(name, Message.ENTER_DATE), Message.ENTER_DATE);
    }

    private AuditFilter filter(String q, String category, String actorId, String userId, String teamId,
            String from, String to) {
        return new AuditFilter(Search.of(q),
                Filters.oneOf("category", category, categories),
                Filters.id("actorId", actorId), Filters.id("userId", userId), Filters.id("teamId", teamId),
                // Up to the whole of the last day.
                day("from", from, 0), day("to", to, 1), List.of());
    }

    @RequiresPermission("platform:audit.log.read")
    @GetMapping("/audit")
    ListPage<AdminViews.AuditEntryView> entries(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String category,
            @RequestParam(required = false) String actorId, @RequestParam(required = false) String userId,
            @RequestParam(required = false) String teamId, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {
        var query = ListQuery.of(page, pageSize, sort, "-at");
        return audit.entries(filter(q, category, actorId, userId, teamId, from, to), query);
    }

    @RequiresPermission("platform:audit.log.read")
    @GetMapping("/audit/export")
    void export(@RequestParam(required = false) String q, @RequestParam(required = false) String category,
            @RequestParam(required = false) String actorId, @RequestParam(required = false) String userId,
            @RequestParam(required = false) String teamId, @RequestParam(required = false) String from,
            @RequestParam(required = false) String to, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        var asked = request.getQueryString() == null ? "" : request.getQueryString();
        var export = audit.export(filter(q, category, actorId, userId, teamId, from, to), asked);
        response.setContentType("text/csv; charset=utf-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"audit-log-"
                + LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC) + ".csv\"");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
        export.write(response.getOutputStream());
    }

    @RequiresPermission("platform:notifications.delivery.read")
    @GetMapping("/deliveries")
    ListPage<AdminViews.Delivery> deliveries(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q, @RequestParam(required = false) String status,
            @RequestParam(required = false) String channel) {
        var query = ListQuery.of(page, pageSize, sort, "-createdAt");
        return directory.deliveries(Search.of(q),
                Filters.oneOf("status", status, "pending", "sending", "sent", "failed", "skipped"),
                Filters.oneOf("channel", channel, "email", "sms", "push"), query);
    }

    // Who has a role shows both: the role, and the people.
    @RequiresPermission("platform:authorization.role.read")
    @GetMapping("/roles/{roleId}/members")
    ListPage<AdminViews.Holder> holders(@PathVariable UUID roleId, @RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String q) {
        directory.requireUserReader();
        var role = roles.get(roleId);
        return directory.holders(role.scope().equals("team"), roleId, null, Search.of(q),
                ListQuery.of(page, pageSize, sort, "name", "team"));
    }

    @RequiresPermission("platform:settings.settings.read")
    @GetMapping("/settings")
    PlatformConfig settings() {
        return settings.read();
    }

    @RequiresPermission("platform:settings.settings.update")
    @PutMapping(path = "/settings", consumes = MediaType.APPLICATION_JSON_VALUE)
    PlatformConfig save(@RequestBody PlatformConfig in) {
        return settings.save(in);
    }
}
