package com.mytechbytes.starterkit.billing.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.dto.BillingFilter;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;

/** Reads a billing list's filters from its address. */
final class BillingFilters {

    static final List<String> INVOICE_STATUSES =
            List.of("draft", "pending", "partially_paid", "paid", "refunded", "cancelled", "overdue");
    /** A team never sees a draft. */
    static final List<String> TEAM_INVOICE_STATUSES = INVOICE_STATUSES.subList(1, INVOICE_STATUSES.size());
    static final List<String> PAYMENT_STATUSES = List.of("pending", "paid", "failed", "refunded", "cancelled");
    static final List<String> SUBSCRIPTION_STATUSES = List.of("active", "cancelled");

    private BillingFilters() {
    }

    private static String oneOf(String name, String value, List<String> allowed) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (allowed.contains(value)) {
            return value;
        }
        var text = Text.of(Message.ONE_OF, Map.of("value1", String.join(", ", allowed)));
        throw ApiException.invalidInputs(Map.of(name, text));
    }

    private static UUID id(String name, String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            if (value.length() == 36) {
                return UUID.fromString(value);
            }
        } catch (IllegalArgumentException e) {
            // said below
        }
        throw ApiException.field(ErrorCode.VALIDATION_FAILED, name, Message.CHOOSE_FROM_LIST);
    }

    /** {@code teamId} is the team whose own pages ask, which no parameter can change; null for administration. */
    static BillingFilter of(Map<String, String> asked, List<String> statuses, UUID teamId) {
        return new BillingFilter(teamId != null ? teamId : id("teamId", asked.get("teamId")),
                id("invoiceId", asked.get("invoiceId")), null, teamId != null,
                oneOf("status", asked.get("status"), statuses),
                oneOf("kind", asked.get("kind"), List.of("payment", "refund")), Search.of(asked.get("q")));
    }
}
