package com.mytechbytes.starterkit.announcements.controller;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.announcements.dto.AnnouncementViews;
import com.mytechbytes.starterkit.announcements.service.Announcements;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.access.SignedIn;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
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

@RestController
@RequestMapping("/api/v1")
class AnnouncementController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String READ = "platform:announcements.announcement.read";
    private static final String UPDATE = "platform:announcements.announcement.update";

    record Shown(List<AnnouncementViews.Shown> items) {
    }

    private final Announcements announcements;

    AnnouncementController(Announcements announcements) {
        this.announcements = announcements;
    }

    private static UUID caller() {
        return Principal.current().orElseThrow(ApiException::unauthorized).userId();
    }

    // Those meant for oneself need only a sign-in.
    @SignedIn
    @GetMapping("/announcements")
    Shown mine() {
        return new Shown(announcements.mine(caller()));
    }

    @SignedIn
    @PostMapping("/announcements/{announcementId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismiss(@PathVariable UUID announcementId) {
        announcements.dismiss(caller(), announcementId);
    }

    @RequiresPermission(READ)
    @GetMapping("/admin/announcements")
    ListPage<AnnouncementViews.Written> list(@RequestParam(required = false) String page,
            @RequestParam(required = false) String pageSize, @RequestParam(required = false) String sort) {
        return announcements.page(ListQuery.of(page, pageSize, sort, "-startsAt"));
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/admin/announcements", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    void publish(@RequestBody AnnouncementViews.Draft in) {
        announcements.publish(in);
    }

    @RequiresPermission(UPDATE)
    @PutMapping(path = "/admin/announcements/{announcementId}", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void change(@PathVariable UUID announcementId, @RequestBody AnnouncementViews.Draft in) {
        announcements.change(announcementId, in);
    }

    @RequiresPermission(UPDATE)
    @DeleteMapping("/admin/announcements/{announcementId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID announcementId) {
        announcements.remove(announcementId);
    }
}
