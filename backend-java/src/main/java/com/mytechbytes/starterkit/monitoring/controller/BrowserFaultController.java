package com.mytechbytes.starterkit.monitoring.controller;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.web.MaxBody;
import com.mytechbytes.starterkit.monitoring.dto.BrowserFaultRequest;
import com.mytechbytes.starterkit.monitoring.service.BrowserFaultService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BrowserFaultController {

    private final BrowserFaultService faults;

    BrowserFaultController(BrowserFaultService faults) {
        this.faults = faults;
    }

    /** Runs before the body is read, so that every try is counted, readable or not. */
    @ModelAttribute
    void admit() {
        faults.admit();
    }

    @OpenToAll
    @MaxBody(16 * 1024)
    @PostMapping(path = "/api/v1/errors", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void report(@RequestBody BrowserFaultRequest report) {
        faults.receive(report);
    }
}
