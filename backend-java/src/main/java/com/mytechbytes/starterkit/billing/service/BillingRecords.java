package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.notifications.dto.Reason;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.notifications.service.Notifier;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import org.springframework.stereotype.Component;

/** What billing writes down, and whom it tells. */
@Component
class BillingRecords {

    static final String READ_INVOICES = "team:billing.invoice.read";

    private final AuditRecorder audit;
    private final Notifier notifier;
    private final RoleService roles;

    // Sample data records what it does, and tells nobody.
    private final ThreadLocal<Boolean> quiet = ThreadLocal.withInitial(() -> false);

    BillingRecords(AuditRecorder audit, Notifier notifier, RoleService roles) {
        this.audit = audit;
        this.notifier = notifier;
        this.roles = roles;
    }

    <T> T quietly(Supplier<T> work) {
        var before = quiet.get();
        quiet.set(true);
        try {
            return work.get();
        } finally {
            quiet.set(before);
        }
    }

    /** {@code details} are names and values in turn. */
    void record(String action, String targetType, UUID target, UUID teamId, Object... details) {
        var metadata = new LinkedHashMap<String, Object>();
        for (var i = 0; i < details.length; i += 2) {
            metadata.put((String) details[i], details[i + 1]);
        }
        audit.record(new AuditEntry(AuditEntry.Category.BILLING, action, targetType, target, teamId, metadata));
    }

    /** Tells those in the team who may read its invoices. */
    void tell(BillingTeam team, Reason event, String path, Map<String, String> data) {
        if (quiet.get()) {
            return;
        }
        for (var userId : roles.membersHolding(team.id(), READ_INVOICES)) {
            var each = new LinkedHashMap<String, String>();
            each.put("Team", team.name());
            each.putAll(data);
            notifier.notify(event, userId, each, path, team.id());
        }
    }

    static String billingPath(UUID teamId) {
        return "/teams/" + teamId + "/billing";
    }

    static String invoicePath(UUID teamId, UUID invoiceId) {
        return billingPath(teamId) + "/invoices/" + invoiceId;
    }
}
