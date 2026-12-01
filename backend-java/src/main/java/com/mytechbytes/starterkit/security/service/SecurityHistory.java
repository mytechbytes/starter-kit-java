package com.mytechbytes.starterkit.security.service;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.audit.service.ActivityWords;
import com.mytechbytes.starterkit.audit.service.AuditReader;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.security.dto.LoginEntry;
import com.mytechbytes.starterkit.security.dto.SecurityEvent;
import com.mytechbytes.starterkit.security.entity.LoginHistory;
import com.mytechbytes.starterkit.security.repository.LoginHistoryRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What has happened to an account. It checks no permission: callers say whose. */
@Service
@Transactional(readOnly = true)
public class SecurityHistory {

    private final LoginHistoryRepository history;
    private final AuditReader audit;

    private final ActivityWords words;

    SecurityHistory(LoginHistoryRepository history, AuditReader audit, ActivityWords words) {
        this.words = words;
        this.history = history;
        this.audit = audit;
    }

    private static LoginEntry entry(LoginHistory login) {
        var device = Device.describe(login.userAgent());
        return new LoginEntry(login.getId(), login.method(), login.success(),
                login.failureReason() == null ? "" : login.failureReason(), device.browser(), device.os(),
                login.ip() == null ? "" : login.ip().getHostAddress(), login.createdAt());
    }

    /** Attempts to sign in: all, or only those that succeeded or failed (success not null). */
    public ListPage<LoginEntry> logins(UUID userId, Boolean success, ListQuery query) {
        var direction = query.descending() ? Sort.Direction.DESC : Sort.Direction.ASC;
        var order = Sort.by(new Sort.Order(direction, "createdAt"), Sort.Order.desc("id"));
        var request = PageRequest.of(query.page() - 1, query.pageSize(), order);
        var page = success == null ? history.of(userId, request) : history.of(userId, success, request);
        return ListPage.of(page.map(SecurityHistory::entry).getContent(), page.getTotalElements(), query);
    }

    public ListPage<SecurityEvent> events(UUID userId, ListQuery query) {
        var page = audit.securityEvents(userId, query);
        List<SecurityEvent> items = page.items().stream().map(item -> {
            var device = Device.describe(item.userAgent());
            // An action without words is shown as recorded, so that the count stays true.
            return new SecurityEvent(item.id(), words.of(item.action()).orElse(item.action()),
                    device.browser(), device.os(), item.ip(), item.at());
        }).toList();
        return new ListPage<>(items, page.total(), page.page(), page.pageSize());
    }
}
