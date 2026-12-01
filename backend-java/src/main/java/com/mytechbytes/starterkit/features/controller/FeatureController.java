package com.mytechbytes.starterkit.features.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.features.dto.Choice;
import com.mytechbytes.starterkit.features.dto.Flag;
import com.mytechbytes.starterkit.features.dto.FlagChange;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class FeatureController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    record States(Map<String, Boolean> features) {
    }

    record Items(List<Flag> items) {
    }

    record Add(String key, String name, String description) {
    }

    private final FeatureFlags features;

    FeatureController(FeatureFlags features) {
        this.features = features;
    }

    /** Asked after each time, so that a switch shows at once. */
    private static ResponseEntity<States> afresh(Map<String, Boolean> states) {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(new States(states));
    }

    // A sign-in screen needs to know too.
    @OpenToAll
    @GetMapping("/features")
    ResponseEntity<States> states() {
        return afresh(features.states());
    }

    @RequiresTeamPermission("team:teams.team.read")
    @GetMapping("/teams/{teamId}/features")
    ResponseEntity<States> ofTeam(@PathVariable UUID teamId) {
        return afresh(features.forTeam(teamId));
    }

    @RequiresPermission("platform:features.flag.read")
    @GetMapping("/admin/features")
    Items list() {
        return new Items(features.all());
    }

    @RequiresPermission("platform:features.flag.update")
    @PostMapping(path = "/admin/features", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    Items add(@RequestBody Add in) {
        features.add(in.key(), in.name(), in.description());
        return list();
    }

    @RequiresPermission("platform:features.flag.update")
    @PatchMapping(path = "/admin/features/{key}", consumes = JSON)
    Items change(@PathVariable String key, @RequestBody FlagChange in) {
        features.update(key, in);
        return list();
    }

    @RequiresPermission("platform:features.flag.update")
    @DeleteMapping("/admin/features/{key}")
    Items remove(@PathVariable String key) {
        features.remove(key);
        return list();
    }

    // Not under the flags' own addresses, where any word names a flag.
    @RequiresPermission("platform:features.flag.read")
    @GetMapping("/admin/feature-targets")
    Map<String, List<Choice>> targets(@RequestParam(required = false) String q) {
        return features.choices(q);
    }
}
