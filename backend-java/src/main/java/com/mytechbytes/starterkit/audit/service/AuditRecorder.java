package com.mytechbytes.starterkit.audit.service;

import java.util.Locale;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.entity.AuditLog;
import com.mytechbytes.starterkit.audit.repository.AuditLogRepository;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Writes the record of what happened and who did it. */
@Service
public class AuditRecorder {

    private final AuditLogRepository entries;

    // Asked for when first needed: a listener may itself record what it does.
    private final ObjectProvider<AuditListener> listeners;

    AuditRecorder(AuditLogRepository entries, ObjectProvider<AuditListener> listeners) {
        this.entries = entries;
        this.listeners = listeners;
    }

    /**
     * Stores the entry. Called inside a transaction, it is kept only if the change it describes is. The actor is the
     * signed-in caller, never taken from the entry; there is none for what the system does by itself.
     */
    @Transactional
    public UUID record(AuditEntry entry) {
        var request = RequestInfo.current();
        var actor = Principal.current().map(Principal::userId).orElse(null);
        // What a program did is told apart from what its maker did by hand.
        var key = Principal.current().map(Principal::key).orElse(null);
        var metadata = entry.metadata();
        if (key != null) {
            var all = new java.util.LinkedHashMap<String, Object>(metadata);
            all.put("apiKey", key.id().toString());
            all.put("apiKeyName", key.name());
            metadata = all;
        }
        var log = new AuditLog(Ids.next(), actor, entry.teamId(),
                entry.category().name().toLowerCase(Locale.ROOT), entry.action(), entry.targetType(), entry.targetId(),
                request.map(RequestInfo::address).orElse(null), request.map(RequestInfo::userAgent).orElse(null),
                metadata);
        var id = entries.save(log).id();
        listeners.orderedStream().forEach(listener -> listener.recorded(id, actor, entry));
        return id;
    }
}
