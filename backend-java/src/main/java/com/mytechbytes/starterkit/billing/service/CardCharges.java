package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import com.mytechbytes.starterkit.billing.entity.Checkout;
import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.PaymentMethod;
import com.mytechbytes.starterkit.billing.repository.CheckoutRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentMethodRepository;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.billing.gateway.OnlineAccounts;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Puts down that a saved card is to be charged. The charge itself is made by the worker, outside any change. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class CardCharges {

    private final PaymentMethodRepository methods;
    private final CheckoutRepository checkouts;
    private final OnlineAccounts accounts;
    private final BillingRecords records;
    private final Clock clock;

    CardCharges(PaymentMethodRepository methods, CheckoutRepository checkouts, OnlineAccounts accounts,
            BillingRecords records, Clock clock) {
        this.methods = methods;
        this.checkouts = checkouts;
        this.accounts = accounts;
        this.records = records;
        this.clock = clock;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /** A plan's invoice, just issued, is charged to the team's saved card if the card's limit covers it. */
    void queue(BillingTeam team, Invoice invoice) {
        var provider = accounts.recurring().orElse(null);
        if (provider == null || invoice.subscriptionId() == null || invoice.outstanding() == 0
                || !provider.chargesIn(invoice.currency())) {
            return;
        }
        for (var method : methods.of(team.id())) {
            if (!PaymentMethod.ACTIVE.equals(method.status()) || !method.provider().equals(provider.name())
                    || !method.currency().equals(invoice.currency())) {
                continue;
            }
            var due = invoice.outstanding();
            if (!provider.payable(due, invoice.currency())) {
                return;
            }
            if (due > method.maxMinor()) {
                records.tell(team, BillingEvent.AUTOPAY_OVER_LIMIT,
                        BillingRecords.invoicePath(invoice.teamId(), invoice.id()),
                        Map.of("Number", invoice.number(), "Amount", Money.format(due, invoice.currency())));
                return;
            }
            insert(invoice, method, due, 1, now());
            return;
        }
    }

    /** Nothing is added while the invoice is already waiting for money. */
    void insert(Invoice invoice, PaymentMethod method, long amount, int attempt, Instant at) {
        if (checkouts.open(invoice.id()).isPresent()) {
            return;
        }
        checkouts.saveAndFlush(Checkout.charge(Ids.next(), new Checkout.Of(invoice.id(), invoice.teamId(),
                method.provider(), amount, invoice.currency()), method.id(), attempt, at.plus(Duration.ofDays(7)), at,
                now()));
    }
}
