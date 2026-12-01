package com.mytechbytes.starterkit.apidoc.controller;

import com.mytechbytes.starterkit.apidoc.service.ApiDocument;
import com.mytechbytes.starterkit.common.access.OpenToAll;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The description of the HTTP interface. A test keeps it and the addresses in step. */
@RestController
class ApiDocumentController {

    private final ApiDocument description;

    ApiDocumentController(ApiDocument description) {
        this.description = description;
    }

    @OpenToAll
    @GetMapping("/api/v1/openapi.yaml")
    ResponseEntity<byte[]> document() {
        return ResponseEntity.ok()
                .header("Content-Type", "application/yaml; charset=utf-8")
                .body(description.yaml());
    }
}
