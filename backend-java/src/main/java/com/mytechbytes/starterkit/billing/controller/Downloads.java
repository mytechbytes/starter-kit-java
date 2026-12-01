package com.mytechbytes.starterkit.billing.controller;

import com.mytechbytes.starterkit.billing.service.InvoiceDocuments;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Hands a document over as a file to keep. */
final class Downloads {

    private Downloads() {
    }

    static ResponseEntity<byte[]> pdf(InvoiceDocuments.Document document) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(document.name()).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(document.bytes());
    }
}
