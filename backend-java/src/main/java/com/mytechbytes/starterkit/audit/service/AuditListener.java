package com.mytechbytes.starterkit.audit.service;

import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;

/**
 * Told of each entry, inside the transaction that records it: what it stores is kept only if the change is. actorId is
 * null for what the program did itself.
 */
public interface AuditListener {

    void recorded(UUID id, UUID actorId, AuditEntry entry);
}
