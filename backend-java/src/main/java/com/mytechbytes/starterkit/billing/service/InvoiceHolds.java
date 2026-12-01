package com.mytechbytes.starterkit.billing.service;

import java.util.UUID;

import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.repository.InvoiceRepository;
import com.mytechbytes.starterkit.common.error.ApiException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Takes an invoice up for a change: its team first, as everywhere, then the invoice. */
@Component
class InvoiceHolds {

    /** An invoice and its team, both locked until the change ends. */
    record Held(BillingTeam team, Invoice invoice) {
    }

    private final InvoiceRepository invoices;
    private final BillingTeams teams;

    InvoiceHolds(InvoiceRepository invoices, BillingTeams teams) {
        this.invoices = invoices;
        this.teams = teams;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Held hold(UUID invoiceId) {
        var teamId = invoices.teamOf(invoiceId).orElseThrow(ApiException::notFound);
        var team = teams.hold(teamId).orElseThrow(ApiException::notFound);
        return new Held(team, invoices.locked(invoiceId).orElseThrow(ApiException::notFound));
    }
}
