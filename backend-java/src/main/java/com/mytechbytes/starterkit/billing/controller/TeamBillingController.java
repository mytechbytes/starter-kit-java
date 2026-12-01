package com.mytechbytes.starterkit.billing.controller;

import com.mytechbytes.starterkit.billing.BillingModule;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import com.mytechbytes.starterkit.billing.service.OnlinePayments;
import com.mytechbytes.starterkit.billing.service.BillingDetailsService;
import com.mytechbytes.starterkit.billing.service.Autopay;
import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.service.BillingReads;
import com.mytechbytes.starterkit.billing.service.InvoiceDocuments;
import com.mytechbytes.starterkit.common.access.OpenToKeys;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresTeamPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A team's own plan, invoices and payments. */
@RestController
@RequestMapping("/api/v1/teams/{teamId}/billing")
class TeamBillingController {

    private static final String SUBSCRIPTION = "team:billing.subscription.read";
    private static final String INVOICES = "team:billing.invoice.read";
    private static final String PAYMENTS = "team:billing.payment.read";
    private static final String PAY = "team:billing.payment.create";
    private static final String DETAILS = "team:billing.details.update";
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    private final BillingReads reads;
    private final InvoiceDocuments documents;
    private final RoleService roles;
    private final FeatureFlags features;

    private final BillingDetailsService details;
    private final Autopay autopay;
    private final OnlinePayments online;

    TeamBillingController(BillingReads reads, InvoiceDocuments documents, RoleService roles, FeatureFlags features,
            BillingDetailsService details, Autopay autopay, OnlinePayments online) {
        this.details = details;
        this.autopay = autopay;
        this.online = online;
        this.features = features;
        this.reads = reads;
        this.documents = documents;
        this.roles = roles;
    }

    /** Nothing of billing is answered while it is switched off. */
    @ModelAttribute
    void whileOn() {
        features.require(BillingModule.FLAG);
    }

    private static UUID me() {
        return Principal.current().map(Principal::userId).orElseThrow(ApiException::unauthorized);
    }

    private boolean may(UUID teamId, String permission) {
        var who = Principal.current().orElseThrow(ApiException::unauthorized);
        return roles.teamPermissions(who.userId(), teamId).contains(permission);
    }

    @RequiresTeamPermission(SUBSCRIPTION)
    @OpenToKeys
    @GetMapping
    BillingViews.TeamSummary summary(@PathVariable UUID teamId) {
        return reads.teamSummary(teamId, may(teamId, INVOICES));
    }

    @RequiresTeamPermission(INVOICES)
    @OpenToKeys
    @GetMapping("/invoices")
    ListPage<BillingViews.Invoice> invoices(@PathVariable UUID teamId, @RequestParam Map<String, String> asked) {
        var query = ListQuery.of(asked.get("page"), asked.get("pageSize"), asked.get("sort"), "-createdAt", "number",
                "dueOn", "total", "team");
        return reads.invoices(BillingFilters.of(asked, BillingFilters.TEAM_INVOICE_STATUSES, teamId), query);
    }

    @RequiresTeamPermission(INVOICES)
    @OpenToKeys
    @GetMapping("/invoices/{invoiceId}")
    BillingViews.InvoiceDetail invoice(@PathVariable UUID teamId, @PathVariable UUID invoiceId) {
        return reads.teamInvoice(teamId, invoiceId, may(teamId, PAYMENTS), may(teamId, PAY));
    }

    @RequiresTeamPermission(INVOICES)
    @GetMapping("/credit-notes/{creditNoteId}/pdf")
    ResponseEntity<byte[]> creditNote(@PathVariable UUID teamId, @PathVariable UUID creditNoteId,
            @RequestParam(required = false) String language) {
        return Downloads.pdf(documents.of(reads.note(teamId, creditNoteId), language));
    }

    @RequiresTeamPermission(SUBSCRIPTION)
    @GetMapping("/details")
    BillingInputs.Details details(@PathVariable UUID teamId) {
        return details.of(teamId);
    }

    @RequiresTeamPermission(DETAILS)
    @PutMapping(path = "/details", consumes = JSON)
    BillingInputs.Details saveDetails(@PathVariable UUID teamId, @RequestBody BillingInputs.Details in) {
        return details.save(me(), teamId, in);
    }

    @RequiresTeamPermission(SUBSCRIPTION)
    @GetMapping("/autopay")
    BillingViews.Autopay autopay(@PathVariable UUID teamId) {
        return autopay.of(teamId, may(teamId, DETAILS));
    }

    @RequiresTeamPermission(DETAILS)
    @PostMapping(path = "/autopay", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.Page startAutopay(@PathVariable UUID teamId, @RequestBody BillingInputs.Mandate in) {
        return new BillingViews.Page(autopay.start(me(), teamId, in.contact(), in.maxAmountMinor()));
    }

    @RequiresTeamPermission(DETAILS)
    @PostMapping("/autopay/check")
    BillingViews.Autopay checkAutopay(@PathVariable UUID teamId) {
        autopay.check(teamId);
        return autopay.of(teamId, true);
    }

    @RequiresTeamPermission(DETAILS)
    @DeleteMapping("/autopay")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeAutopay(@PathVariable UUID teamId) {
        autopay.remove(me(), teamId);
    }

    @RequiresTeamPermission(PAY)
    @PostMapping("/invoices/{invoiceId}/pay")
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.Started pay(@PathVariable UUID teamId, @PathVariable UUID invoiceId) {
        return online.pay(me(), teamId, invoiceId);
    }

    @RequiresTeamPermission(PAY)
    @PostMapping("/checkouts/{checkoutId}/check")
    BillingViews.Checkout check(@PathVariable UUID teamId, @PathVariable UUID checkoutId) {
        return online.check(teamId, checkoutId);
    }

    @RequiresTeamPermission(INVOICES)
    @OpenToKeys
    @GetMapping("/invoices/{invoiceId}/pdf")
    ResponseEntity<byte[]> pdf(@PathVariable UUID teamId, @PathVariable UUID invoiceId,
            @RequestParam(required = false) String language) {
        return Downloads.pdf(documents.of(reads.teamInvoice(teamId, invoiceId, false, false), language));
    }

    @RequiresTeamPermission(PAYMENTS)
    @OpenToKeys
    @GetMapping("/payments")
    ListPage<BillingViews.Payment> payments(@PathVariable UUID teamId, @RequestParam Map<String, String> asked) {
        var query = ListQuery.of(asked.get("page"), asked.get("pageSize"), asked.get("sort"), "-createdAt", "paidOn",
                "amount", "team");
        return reads.payments(BillingFilters.of(asked, BillingFilters.PAYMENT_STATUSES, teamId), query, false);
    }
}
