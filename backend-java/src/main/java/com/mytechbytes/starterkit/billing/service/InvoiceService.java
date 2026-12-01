package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingEvent;
import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import com.mytechbytes.starterkit.billing.repository.CreditNoteRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.dto.Party;
import com.mytechbytes.starterkit.billing.entity.Invoice;
import com.mytechbytes.starterkit.billing.entity.InvoiceItem;
import com.mytechbytes.starterkit.billing.repository.InvoiceItemRepository;
import com.mytechbytes.starterkit.billing.repository.InvoiceRepository;
import com.mytechbytes.starterkit.billing.repository.PaymentRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Drafts, issuing and cancelling. */
@Service
@Transactional
public class InvoiceService {

    private static final int MOST_ITEMS = 100;
    private static final int MOST_QUANTITY = 100_000;
    private static final String CREATE = "platform:billing.invoice.create";
    private static final String UPDATE = "platform:billing.invoice.update";

    private final InvoiceRepository invoices;
    private final InvoiceItemRepository lines;
    private final PaymentRepository payments;
    private final BillingTeams teams;
    private final BillingSettings settings;
    private final BillingRecords records;
    private final Permissions permissions;
    private final PlatformSettings platform;
    private final InvoiceHolds holds;
    private final BillingDetailsService details;
    private final CreditService credit;
    private final CreditNoteRepository notes;
    private final CardCharges charges;
    private final JsonMapper json;
    private final Clock clock;

    InvoiceService(InvoiceRepository invoices, InvoiceItemRepository lines, PaymentRepository payments,
            BillingTeams teams, BillingSettings settings, BillingRecords records, Permissions permissions,
            PlatformSettings platform, JsonMapper json, Clock clock, InvoiceHolds holds,
            BillingDetailsService details, CreditService credit, CreditNoteRepository notes, CardCharges charges) {
        this.holds = holds;
        this.details = details;
        this.credit = credit;
        this.notes = notes;
        this.charges = charges;
        this.invoices = invoices;
        this.lines = lines;
        this.payments = payments;
        this.teams = teams;
        this.settings = settings;
        this.records = records;
        this.permissions = permissions;
        this.platform = platform;
        this.json = json;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /** What a draft is to say, checked and added up. */
    private record Composed(String currency, long subtotalMinor, String taxLabel, int taxRateBps, LocalDate dueOn,
            String notes, List<BillingInputs.Line> items) {
    }

    private Composed compose(BillingInputs.Draft in) {
        var due = Checks.day("dueOn", in.dueOn());
        var problems = new LinkedHashMap<String, Text>();
        if (Money.currency(in.currency()).isEmpty()) {
            problems.put("currency", Text.of(BillingMessage.CHOOSE_CURRENCY));
        }
        var sent = in.items() == null ? List.<BillingInputs.Line>of() : in.items();
        if (sent.isEmpty() || sent.size() > MOST_ITEMS) {
            problems.put("items", Text.of(BillingMessage.INVOICE_LINES, Map.of("maxItems", MOST_ITEMS)));
        }
        var subtotal = 0L;
        var items = new ArrayList<BillingInputs.Line>();
        // No more are looked at than an invoice may have.
        for (var i = 0; i < Math.min(sent.size(), MOST_ITEMS); i++) {
            var line = sent.get(i) == null ? new BillingInputs.Line("", 0, 0) : sent.get(i);
            var at = "items." + i + ".";
            var description = Checks.trimmed(line.description());
            if (description.isEmpty() || Checks.longerThan(description, 200)) {
                problems.put(at + "description", Text.of(BillingMessage.LINE_DESCRIPTION));
            }
            if (line.quantity() < 1 || line.quantity() > MOST_QUANTITY) {
                problems.put(at + "quantity", Text.of(BillingMessage.LINE_QUANTITY));
            }
            if (line.unitAmountMinor() < 0 || line.unitAmountMinor() > Money.MOST) {
                problems.put(at + "unitAmountMinor", Text.of(BillingMessage.PRICE_NONE_OR_MORE));
            } else if (line.quantity() >= 1 && line.unitAmountMinor() > Money.MOST / line.quantity()) {
                problems.put(at + "unitAmountMinor", Text.of(BillingMessage.LINE_TOO_MUCH));
            } else {
                subtotal += line.quantity() * line.unitAmountMinor(); // at most MOST_ITEMS times MOST
            }
            items.add(new BillingInputs.Line(description, line.quantity(), line.unitAmountMinor()));
        }
        var rule = settings.get().tax();
        var label = in.taxLabel() == null ? rule.label() : in.taxLabel().strip();
        var rate = in.taxRateBps() == null ? rule.rateBps() : in.taxRateBps();
        if (Checks.longerThan(label, 30)) {
            problems.put("taxLabel", BillingSettings.atMost(30));
        }
        if (rate < 0 || rate > 10_000) {
            problems.put("taxRateBps", Text.of(BillingMessage.TAX_RATE));
        }
        var notes = Checks.trimmed(in.notes());
        if (Checks.longerThan(notes, 1000)) {
            problems.put("notes", BillingSettings.atMost(1000));
        }
        if (due != null && (due.isBefore(today()) || due.isAfter(today().plusYears(2)))) {
            problems.put("dueOn", Text.of(BillingMessage.DUE_DAY));
        }
        if (problems.isEmpty() && subtotal > Money.MOST) {
            problems.put("items", Text.of(BillingMessage.TOTAL_TOO_MUCH));
        }
        if (problems.isEmpty() && subtotal + Money.tax(subtotal, rate) > Money.MOST) {
            problems.put("items", Text.of(BillingMessage.TOTAL_TOO_MUCH));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        return new Composed(in.currency(), subtotal, label, rate, due, notes, items);
    }

    private void write(Invoice invoice, Composed draft) {
        var tax = TaxRules.assess(settings.get(), details.of(invoice.teamId()), draft.subtotalMinor(),
                draft.taxLabel(), draft.taxRateBps(), false);
        invoice.write(draft.currency(), draft.subtotalMinor(), 0, "", assessment(tax), draft.dueOn(), draft.notes());
    }

    Invoice.Assessment assessment(TaxRules.Assessed tax) {
        return new Invoice.Assessment(tax.label(), tax.rateBps(), tax.minor(), json.writeValueAsString(tax.lines()),
                tax.place(), tax.code(), tax.note());
    }

    private void writeLines(UUID invoiceId, List<BillingInputs.Line> items) {
        for (var i = 0; i < items.size(); i++) {
            var line = items.get(i);
            lines.save(new InvoiceItem(Ids.next(), invoiceId, i, line.description(), line.quantity(),
                    line.unitAmountMinor()));
        }
    }

    public UUID create(UUID by, BillingInputs.Draft in) {
        permissions.require(by, CREATE);
        var draft = compose(in);
        var team = in.teamId() == null ? null : teams.hold(in.teamId()).orElse(null);
        if (team == null || team.deleted()) {
            throw Checks.field("teamId", BillingMessage.BILL_CHOOSE_TEAM);
        }
        var invoice = new Invoice(Ids.next(), team.id(), by, now());
        write(invoice, draft);
        invoice = invoices.saveAndFlush(invoice);
        writeLines(invoice.id(), draft.items());
        records.record("billing.invoice_created", "invoice", invoice.id(), team.id(), "totalMinor",
                invoice.totalMinor(), "currency", invoice.currency());
        return invoice.id();
    }

    public void update(UUID by, UUID invoiceId, BillingInputs.Draft in) {
        permissions.require(by, UPDATE);
        var draft = compose(in);
        var invoice = holds.hold(invoiceId).invoice();
        if (!Invoice.DRAFT.equals(invoice.status())) {
            throw Checks.conflict(BillingMessage.DRAFT_ONLY);
        }
        write(invoice, draft);
        lines.clear(invoiceId);
        writeLines(invoiceId, draft.items());
        records.record("billing.invoice_updated", "invoice", invoiceId, invoice.teamId(), "totalMinor",
                invoice.totalMinor(), "currency", invoice.currency());
    }

    public void issue(UUID by, UUID invoiceId) {
        permissions.require(by, UPDATE);
        var held = holds.hold(invoiceId);
        if (!Invoice.DRAFT.equals(held.invoice().status())) {
            throw Checks.conflict(BillingMessage.ISSUED_ALREADY);
        }
        if (held.team().deleted()) {
            throw Checks.conflict(BillingMessage.INVOICE_TEAM_DELETED);
        }
        if (held.invoice().totalMinor() == 0) {
            throw Checks.conflict(BillingMessage.INVOICE_FOR_NOTHING);
        }
        issue(held.team(), held.invoice());
    }

    /** Numbers a draft, fixes who it is from and to, and tells the team. The caller holds the team. */
    void issue(BillingTeam team, Invoice invoice) {
        var rules = settings.get();
        var today = today();
        var number = "INV-%d-%06d".formatted(today.getYear(), invoices.nextNumber(today.getYear()));
        var due = invoice.dueOn() == null || invoice.dueOn().isBefore(today) ? today.plusDays(rules.dueDays())
                : invoice.dueOn();
        var from = rules.seller();
        if (from.name().isEmpty()) {
            from = new Party(platform.workspaceName(), "", "", from.address(), from.taxId(), "", "");
        }
        var theirs = details.of(team.id());
        var to = new Party(theirs.legalName().isEmpty() ? team.name() : theirs.legalName(), team.ownerName(),
                team.ownerEmail(), theirs.address(), theirs.taxId(), theirs.country(), theirs.state());
        // With GST, tax is worked out again for who the buyer is on the day of issue.
        if (TaxRules.GST.equals(rules.tax().mode())) {
            invoice.assess(assessment(TaxRules.assess(rules, theirs,
                    invoice.subtotalMinor() - invoice.discountMinor(), invoice.taxLabel(), invoice.taxRateBps(),
                    true)));
        }
        invoice.issue(number, now(), due, json.writeValueAsString(to), json.writeValueAsString(from));
        records.record("billing.invoice_issued", "invoice", invoice.id(), team.id(), "number", number, "totalMinor",
                invoice.totalMinor(), "currency", invoice.currency());
        credit.use(invoice);
        charges.queue(team, invoice);
        records.tell(team, BillingEvent.INVOICE_ISSUED, BillingRecords.invoicePath(team.id(), invoice.id()),
                Map.of("Number", number, "Amount",
                        Money.format(invoice.totalMinor() - invoice.creditedMinor(), invoice.currency()), "Due",
                        due.toString()));
    }

    public void cancel(UUID by, UUID invoiceId) {
        permissions.require(by, UPDATE);
        var held = holds.hold(invoiceId);
        var invoice = held.invoice();
        if (Invoice.CANCELLED.equals(invoice.status())) {
            throw Checks.conflict(BillingMessage.INVOICE_CANCELLED_ALREADY);
        }
        if (invoice.paidMinor() != invoice.refundedMinor() || payments.awaited(invoiceId) > 0) {
            throw Checks.conflict(BillingMessage.MONEY_HELD);
        }
        if (notes.notedAgainst(invoiceId) > 0) {
            throw Checks.conflict(BillingMessage.CREDIT_NOTE_STAYS);
        }
        if (invoice.creditedMinor() > 0) {
            credit.release(invoice);
        }
        invoice.cancel(now());
        records.record("billing.invoice_cancelled", "invoice", invoiceId, invoice.teamId());
        // Nobody hears of a draft's end, which they never saw.
        if (invoice.number() != null && !held.team().deleted()) {
            records.tell(held.team(), BillingEvent.INVOICE_CANCELLED,
                    BillingRecords.invoicePath(invoice.teamId(), invoiceId), Map.of("Number", invoice.number()));
        }
    }

    // To the database's own precision, so that what is written back later is what was read.
    private java.time.Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
