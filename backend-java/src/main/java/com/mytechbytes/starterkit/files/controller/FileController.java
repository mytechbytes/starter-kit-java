package com.mytechbytes.starterkit.files.controller;

import java.util.UUID;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.SignedIn;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.files.service.FileViewer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FileController {

    private final FileViewer files;

    FileController(FileViewer files) {
        this.files = files;
    }

    @SignedIn
    @GetMapping("/api/v1/files/{fileId}")
    ResponseEntity<byte[]> file(@PathVariable UUID fileId) {
        var who = Principal.current().orElseThrow(ApiException::unauthorized);
        var content = files.view(who.userId(), fileId);
        // A new upload gets a new address, so a browser may keep this one; no shared cache may.
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, content.contentType())
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=86400, immutable").body(content.data());
    }
}
