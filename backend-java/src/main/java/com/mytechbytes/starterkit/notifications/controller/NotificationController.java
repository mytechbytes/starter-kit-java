package com.mytechbytes.starterkit.notifications.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.integration.push.Subscription;
import com.mytechbytes.starterkit.notifications.dto.Chosen;
import com.mytechbytes.starterkit.notifications.dto.NotificationResponse;
import com.mytechbytes.starterkit.notifications.dto.Preferences;
import com.mytechbytes.starterkit.notifications.dto.PushState;
import com.mytechbytes.starterkit.notifications.service.NotificationCenter;
import com.mytechbytes.starterkit.notifications.service.PushDevices;
import com.mytechbytes.starterkit.security.service.Device;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A person's own notifications, choices and browsers. */
@RestController
@RequestMapping("/api/v1/notifications")
class NotificationController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String READ = "own:notifications.notification.read";
    private static final String UPDATE = "own:notifications.notification.update";

    record Ids(List<UUID> ids) {
    }

    record Changes(List<Chosen> changes) {
    }

    private final NotificationCenter center;
    private final PushDevices devices;

    NotificationController(NotificationCenter center, PushDevices devices) {
        this.center = center;
        this.devices = devices;
    }

    private static Principal caller() {
        return Principal.current().orElseThrow(ApiException::unauthorized);
    }

    @RequiresPermission(READ)
    @GetMapping
    ListPage<NotificationResponse> list(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort,
            @RequestParam(required = false) String status, @RequestParam(required = false) String category,
            @RequestParam(required = false) String q) {
        var query = ListQuery.of(page, pageSize, sort, "-createdAt", "createdAt");
        return center.list(caller().userId(), status, category, Search.of(q), query);
    }

    @RequiresPermission(READ)
    @GetMapping("/summary")
    Map<String, Long> summary() {
        return Map.of("unread", center.unread(caller().userId()));
    }

    private Map<String, Integer> changed(String what, Ids in) {
        return Map.of("changed", center.change(caller().userId(), what, in.ids()));
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/read", consumes = JSON)
    Map<String, Integer> read(@RequestBody Ids in) {
        return changed("read", in);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/unread", consumes = JSON)
    Map<String, Integer> unread(@RequestBody Ids in) {
        return changed("unread", in);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/archive", consumes = JSON)
    Map<String, Integer> archive(@RequestBody Ids in) {
        return changed("archive", in);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/restore", consumes = JSON)
    Map<String, Integer> restore(@RequestBody Ids in) {
        return changed("restore", in);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/delete", consumes = JSON)
    Map<String, Integer> delete(@RequestBody Ids in) {
        return changed("delete", in);
    }

    @RequiresPermission(UPDATE)
    @PostMapping("/read-all")
    Map<String, Integer> readAll() {
        return Map.of("changed", center.readAll(caller().userId()));
    }

    @RequiresPermission(READ)
    @GetMapping("/preferences")
    Preferences preferences() {
        return center.preferences(caller().userId());
    }

    @RequiresPermission(UPDATE)
    @PutMapping(path = "/preferences", consumes = JSON)
    Preferences choose(@RequestBody Changes in) {
        var id = caller().userId();
        center.choose(id, in.changes());
        return center.preferences(id);
    }

    @RequiresPermission(READ)
    @GetMapping("/push")
    PushState push() {
        var who = caller();
        return devices.state(who.userId(), who.sessionId());
    }

    private boolean subscribe(Subscription subscription, HttpServletRequest request, boolean onlyKnown) {
        var who = caller();
        var name = Device.describe(request.getHeader("User-Agent")).label();
        return devices.save(who.userId(), who.sessionId(), subscription, name, onlyKnown);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/push/devices", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void register(@RequestBody Subscription in, HttpServletRequest request) {
        subscribe(in, request, false);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/push/refresh", consumes = JSON)
    Map<String, Boolean> refresh(@RequestBody Subscription in, HttpServletRequest request) {
        return Map.of("registered", subscribe(in, request, true));
    }

    @RequiresPermission(UPDATE)
    @DeleteMapping("/push/devices/{deviceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID deviceId) {
        devices.remove(caller().userId(), deviceId);
    }
}
