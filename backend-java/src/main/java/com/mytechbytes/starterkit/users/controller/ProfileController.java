package com.mytechbytes.starterkit.users.controller;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.users.dto.ProfileInput;
import com.mytechbytes.starterkit.users.dto.ProfileResponse;
import com.mytechbytes.starterkit.users.service.ProfileService;
import com.mytechbytes.starterkit.users.service.ProfileViews;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The addresses of one's own profile. Each concerns the signed-in person only. */
@RestController
@RequestMapping("/api/v1/profile")
class ProfileController {

    private static final String READ = "own:profile.profile.read";
    private static final String UPDATE = "own:profile.profile.update";
    /** The largest picture file accepted. */
    private static final long MAX_UPLOAD = 5L << 20;

    record LanguageRequest(String language) {
    }

    private final ProfileService profiles;
    private final ProfileViews views;
    private final Clock clock;

    ProfileController(ProfileService profiles, ProfileViews views, Clock clock) {
        this.profiles = profiles;
        this.views = views;
        this.clock = clock;
    }

    private static UUID caller() {
        return Principal.current().orElseThrow(ApiException::unauthorized).userId();
    }

    @RequiresPermission(READ)
    @GetMapping
    ProfileResponse show() {
        return views.of(caller());
    }

    /** The email address, mobile number and role are not part of the form: each has its own way to change. */
    @RequiresPermission(UPDATE)
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ProfileResponse update(@RequestBody ProfileInput input) {
        var id = caller();
        profiles.update(id, input);
        return views.of(id);
    }

    @RequiresPermission(UPDATE)
    @PutMapping(path = "/language", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void language(@RequestBody LanguageRequest in) {
        profiles.setLanguage(caller(), in.language());
    }

    private static ApiException pictureProblem(Message message) {
        return ApiException.invalid(Map.of("picture", message), message);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ProfileResponse upload(@RequestParam(name = "picture", required = false) MultipartFile picture)
            throws IOException {
        var id = caller();
        if (picture == null) {
            throw pictureProblem(Message.CHOOSE_PICTURE);
        }
        if (picture.getSize() > MAX_UPLOAD) {
            throw pictureProblem(Message.PICTURE_SIZE);
        }
        profiles.setPicture(id, picture.getBytes());
        return views.of(id);
    }

    @RequiresPermission(UPDATE)
    @DeleteMapping("/avatar")
    ProfileResponse remove() {
        var id = caller();
        profiles.removePicture(id);
        return views.of(id);
    }

    @RequiresPermission(READ)
    @GetMapping("/activity")
    Map<String, List<ProfileViews.Activity>> activity() {
        return Map.of("items", views.activity(caller()));
    }

    @RequiresPermission(READ)
    @GetMapping("/export")
    Map<String, Object> export() {
        return views.export(caller(), clock.instant());
    }
}
