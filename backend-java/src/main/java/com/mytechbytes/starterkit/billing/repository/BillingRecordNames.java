package com.mytechbytes.starterkit.billing.repository;

import java.util.Map;
import java.util.Optional;

import com.mytechbytes.starterkit.admin.dto.RecordNames;
import org.springframework.stereotype.Component;

/** What the administrators' lists name of billing's records. */
@Component
class BillingRecordNames implements RecordNames {

    @Override
    public Map<String, String> targetNames() {
        return Map.of("plan", "SELECT name FROM plans WHERE id = a.target_id",
                "invoice", "SELECT number FROM invoices WHERE id = a.target_id",
                "coupon", "SELECT code FROM coupons WHERE id = a.target_id",
                "credit_note", "SELECT number FROM credit_notes WHERE id = a.target_id");
    }

    @Override
    public Optional<String> teamPlan() {
        return Optional.of("SELECT p.name FROM subscriptions s JOIN plans p ON p.id = s.plan_id "
                + "WHERE s.team_id = t.id AND s.status = 'active'");
    }
}
