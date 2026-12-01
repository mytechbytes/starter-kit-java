package com.mytechbytes.starterkit.billing.service;

import java.util.List;
import java.util.UUID;

import com.mytechbytes.starterkit.billing.BillingModule;
import com.mytechbytes.starterkit.billing.dto.BillingFigures;
import com.mytechbytes.starterkit.billing.repository.BillingLookups;
import com.mytechbytes.starterkit.common.modules.Searchable;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import org.springframework.stereotype.Component;

/** Invoices, which search finds by number or team while billing is on. */
@Component
class InvoiceSearch implements Searchable {

    private final BillingLookups lookups;
    private final FeatureFlags features;

    InvoiceSearch(BillingLookups lookups, FeatureFlags features) {
        this.lookups = lookups;
        this.features = features;
    }

    @Override
    public String key() {
        return "invoices";
    }

    @Override
    public String all() {
        return "platform:billing.invoice.read";
    }

    @Override
    public String inTeam() {
        return "team:billing.invoice.read";
    }

    @Override
    public boolean on() {
        return features.enabled(BillingModule.FLAG);
    }

    @Override
    public List<?> everywhere(String words, int most) {
        return found(lookups.invoices(words, null, most), true);
    }

    @Override
    public List<?> among(String words, List<UUID> teams, int most) {
        return found(lookups.invoices(words, teams, most), false);
    }

    private static List<BillingFigures.FoundInvoice> found(List<Object[]> rows, boolean administration) {
        return rows.stream().map(row -> new BillingFigures.FoundInvoice((UUID) row[0], (String) row[1], (UUID) row[2],
                (String) row[3], (String) row[4], ((Number) row[5]).longValue(), (String) row[6], administration))
                .toList();
    }
}
