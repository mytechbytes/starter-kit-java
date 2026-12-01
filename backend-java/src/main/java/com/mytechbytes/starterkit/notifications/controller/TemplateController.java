package com.mytechbytes.starterkit.notifications.controller;

import java.util.List;
import java.util.Map;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.notifications.dto.Template;
import com.mytechbytes.starterkit.notifications.service.TemplateEditor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The wording of every message, for those who may change it. */
@RestController
@RequestMapping("/api/v1/admin/notification-templates")
class TemplateController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String READ = "platform:notifications.template.read";
    private static final String UPDATE = "platform:notifications.template.update";

    record Written(String subject, String body) {
    }

    private final TemplateEditor editor;

    TemplateController(TemplateEditor editor) {
        this.editor = editor;
    }

    @RequiresPermission(READ)
    @GetMapping
    Map<String, List<Template>> list(@RequestParam(required = false) String language) {
        return Map.of("items", editor.list(language));
    }

    @RequiresPermission(UPDATE)
    @PutMapping(path = "/{event}/{channel}", consumes = JSON)
    Template save(@PathVariable String event, @PathVariable String channel,
            @RequestParam(required = false) String language, @RequestBody Written in) {
        var by = Principal.current().orElseThrow(ApiException::unauthorized).userId();
        return editor.save(by, event, channel, language, in.subject(), in.body());
    }

    @RequiresPermission(UPDATE)
    @DeleteMapping("/{event}/{channel}")
    Template reset(@PathVariable String event, @PathVariable String channel,
            @RequestParam(required = false) String language) {
        return editor.reset(event, channel, language);
    }

    @RequiresPermission(UPDATE)
    @PostMapping(path = "/{event}/{channel}/preview", consumes = JSON)
    Template.Wording preview(@PathVariable String event, @PathVariable String channel, @RequestBody Written in) {
        return editor.preview(event, channel, in.subject(), in.body());
    }
}
