package com.mytechbytes.starterkit.files.dto;

import java.util.UUID;

/** Whose a file is and where its bytes are. */
public record FileRecord(UUID id, UUID ownerUserId, UUID teamId, String storageKey, String contentType) {
}
