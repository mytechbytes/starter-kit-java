package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.mytechbytes.starterkit.billing.dto.BillingViews.TaxLine;
import com.mytechbytes.starterkit.billing.entity.CreditApplication;
import com.mytechbytes.starterkit.billing.entity.CreditNote;
import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.Subscription;
import com.mytechbytes.starterkit.billing.repository.CreditApplicationRepository;
import com.mytechbytes.starterkit.billing.repository.CreditNoteRepository;
import com.mytechbytes.starterkit.billing.repository.InvoiceRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.id.Ids;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Credit notes. A plan changed before its period ends gives back what is unused: first by owing less, and what was
 * already paid becomes the team's credit, which its next invoices take. The caller holds the team.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class CreditService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final CreditNoteRepository notes;
    private final CreditApplicationRepository applications;
    private final InvoiceRepository invoices;
    private final PaymentRepository payments;
    private final BillingRecords records;
    private final JsonMapper json;
    private final Clock clock;

    CreditService(CreditNoteRepository notes, CreditApplicationRepository applications, InvoiceRepository invoices,
            PaymentRepository payments, BillingRecords records, JsonMapper json, Clock clock) {
        this.notes = notes;
        this.applications = applications;
        this.invoices = invoices;
        this.payments = payments;
        this.records = records;
        this.json = json;
        this.clock = clock;
    }

    /** {@code amount} times {@code part} over {@code whole}, halves rounded up, without overflowing on the way. */
    static long share(long amount, long part, long whole) {
        var twice = BigInteger.valueOf(amount).multiply(BigInteger.valueOf(part)).shiftLeft(1)
                .add(BigInteger.valueOf(whole));
        return twice.divide(BigInteger.valueOf(whole).shiftLeft(1)).longValueExact();
    }

    /** A credit note's share of each part of the tax; the last takes what rounding leaves. */
    static List<TaxLine> shareLines(List<TaxLine> lines, long tax, long whole) {
        var out = new ArrayList<TaxLine>();
        var left = tax;
        for (var i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            var part = i == lines.size() - 1 ? left : Math.min(share(line.minor(), tax, whole), left);
            out.add(new TaxLine(line.label(), line.rateBps(), part));
            left -= part;
        }
        return out;
    }

    /** Takes back what a replaced subscription's current period will not be used for, from {@code from} on. */
    void creditUnused(BillingTeam team, Subscription subscription, String planName, LocalDate from) {
        if (subscription.periodEnd() == null || subscription.inTrial(from)) {
            return;
        }
        if (from.isBefore(subscription.periodStart())) {
            from = subscription.periodStart();
        }
        var unused = ChronoUnit.DAYS.between(from, subscription.periodEnd());
        var whole = ChronoUnit.DAYS.between(subscription.periodStart(), subscription.periodEnd());
        if (unused <= 0 || whole <= 0) {
            return;
        }
        // Without an invoice nothing was asked: a free plan, or one since cancelled.
        var found = invoices.ofPeriod(subscription.id(), subscription.periodStart());
        if (found.isEmpty()) {
            return;
        }
        var invoice = invoices.locked(found.get()).orElseThrow();
        var open = Math.max(invoice.outstanding() - payments.awaited(invoice.id()), 0);
        var held = Math.max(invoice.paidMinor() - invoice.refundedMinor() - invoice.convertedMinor()
                - payments.returning(invoice.id()), 0);
        var value = Math.min(Math.min(share(invoice.totalMinor(), unused, whole), open + held),
                invoice.totalMinor() - notes.notedAgainst(invoice.id()));
        if (value <= 0) {
            return;
        }
        var forgiven = Math.min(value, open);
        var today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        var number = "CN-%d-%06d".formatted(today.getYear(), notes.nextNumber(today.getYear()));
        var tax = share(invoice.taxMinor(), value, invoice.totalMinor());
        var lines = shareLines(json.readValue(invoice.taxLines(), new TypeReference<List<TaxLine>>() { }), tax,
                invoice.taxMinor());
        var reason = planName + " plan not used from " + from.format(DAY) + " to "
                + subscription.periodEnd().minusDays(1).format(DAY);
        var note = notes.saveAndFlush(new CreditNote(Ids.next(), new CreditNote.Facts(number, invoice.teamId(),
                invoice.id(), invoice.currency(), value - tax, invoice.taxLabel(), invoice.taxRateBps(), tax, value,
                forgiven, reason, invoice.billedTo(), invoice.billedFrom(), json.writeValueAsString(lines),
                invoice.placeOfSupply(), invoice.taxCode()),
                Principal.current().map(Principal::userId).orElse(null),
                clock.instant().truncatedTo(ChronoUnit.MICROS)));
        invoice.credit(invoice.creditedMinor() + forgiven, invoice.convertedMinor() + value - forgiven);
        records.record("billing.credit_note_issued", "credit_note", note.id(), note.teamId(), "number", number,
                "invoice", invoice.number(), "totalMinor", value, "currency", note.currency());
        records.tell(team, BillingEvent.CREDIT_NOTE_ISSUED, BillingRecords.invoicePath(invoice.teamId(), invoice.id()),
                Map.of("Number", number, "Invoice", invoice.number(), "Amount",
                        Money.format(value, note.currency())));
    }

    /** Puts the team's credit in the invoice's currency towards it, oldest first. */
    void use(Invoice invoice) {
        if (invoice.outstanding() == 0) {
            return;
        }
        for (var note : notes.withCredit(invoice.teamId(), invoice.currency())) {
            var amount = Math.min(note.balanceMinor() - applications.used(note.id()), invoice.outstanding());
            if (amount <= 0) {
                continue;
            }
            applications.save(new CreditApplication(Ids.next(), note.id(), invoice.id(), invoice.teamId(), amount,
                    clock.instant().truncatedTo(ChronoUnit.MICROS)));
            invoice.credit(invoice.creditedMinor() + amount, invoice.convertedMinor());
            records.record("billing.credit_applied", "invoice", invoice.id(), invoice.teamId(), "invoice",
                    invoice.number(), "creditNote", note.number(), "amountMinor", amount, "currency",
                    invoice.currency());
            if (invoice.outstanding() == 0) {
                break;
            }
        }
    }

    /** Gives back to their notes what was put towards an invoice now cancelled. */
    void release(Invoice invoice) {
        applications.release(invoice.id(), clock.instant().truncatedTo(ChronoUnit.MICROS));
        invoice.credit(0, invoice.convertedMinor());
    }
}
