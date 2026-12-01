package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.admin.service.DashboardPart;
import com.mytechbytes.starterkit.billing.BillingModule;
import com.mytechbytes.starterkit.billing.dto.BillingFigures;
import com.mytechbytes.starterkit.billing.repository.BillingLookups;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import org.springframework.stereotype.Component;

/** The money, on the administrators' dashboard, for those who may see payments, while billing is on. */
@Component
class BillingDashboard implements DashboardPart {

    private final BillingLookups lookups;
    private final FeatureFlags features;

    BillingDashboard(BillingLookups lookups, FeatureFlags features) {
        this.lookups = lookups;
        this.features = features;
    }

    @Override
    public String key() {
        return "payments";
    }

    @Override
    public String needs() {
        return "platform:billing.payment.read";
    }

    @Override
    public Object read() {
        return !features.enabled(BillingModule.FLAG) ? null
                : lookups.money().stream().map(row -> new BillingFigures.Money((String) row[0],
                        ((Number) row[1]).longValue(), ((Number) row[2]).longValue(), ((Number) row[3]).longValue()))
                        .toList();
    }
}
