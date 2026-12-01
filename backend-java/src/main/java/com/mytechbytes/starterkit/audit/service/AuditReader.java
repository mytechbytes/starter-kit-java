package com.mytechbytes.starterkit.audit.service;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.dto.AuditItem;
import com.mytechbytes.starterkit.audit.entity.AuditLog;
import com.mytechbytes.starterkit.audit.repository.AuditLogRepository;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the record, for the person it concerns. It checks no permission: callers say whose. */
@Service
@Transactional(readOnly = true)
public class AuditReader {

    private final AuditLogRepository entries;

    AuditReader(AuditLogRepository entries) {
        this.entries = entries;
    }

    private static AuditItem item(AuditLog entry) {
        return new AuditItem(entry.id(), entry.action(), entry.createdAt(),
                entry.ip() == null ? "" : entry.ip().getHostAddress(), entry.userAgent());
    }

    /** The newest things a person did. */
    public List<AuditItem> doneBy(UUID actorId, int most) {
        return entries.doneBy(actorId, Limit.of(most)).stream().map(AuditReader::item).toList();
    }

    /** What a person did to their account and what was done to it. Sign-ins have a history of their own. */
    public ListPage<AuditItem> securityEvents(UUID userId, ListQuery query) {
        var direction = query.descending() ? Sort.Direction.DESC : Sort.Direction.ASC;
        var order = Sort.by(new Sort.Order(direction, "createdAt"), Sort.Order.desc("id"));
        var page = entries.concerning(userId, PageRequest.of(query.page() - 1, query.pageSize(), order));
        return ListPage.of(page.map(AuditReader::item).getContent(), page.getTotalElements(), query);
    }
}
