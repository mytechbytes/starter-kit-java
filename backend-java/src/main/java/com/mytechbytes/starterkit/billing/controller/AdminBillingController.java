package com.mytechbytes.starterkit.billing.controller;

import com.mytechbytes.starterkit.billing.BillingModule;
import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import com.mytechbytes.starterkit.billing.service.OnlinePayments;
import com.mytechbytes.starterkit.billing.service.CouponService;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.service.BillingReads;
import com.mytechbytes.starterkit.billing.service.BillingSettings;
import com.mytechbytes.starterkit.billing.service.InvoiceDocuments;
import com.mytechbytes.starterkit.billing.service.InvoiceService;
import com.mytechbytes.starterkit.billing.service.PaymentService;
import com.mytechbytes.starterkit.billing.service.PlanService;
import com.mytechbytes.starterkit.billing.service.SubscriptionService;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.list.ListPage;
import com.mytechbytes.starterkit.common.list.ListQuery;
import com.mytechbytes.starterkit.common.list.Search;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Billing as those who run the platform see and change it. */
@RestController
@RequestMapping("/api/v1/admin/billing")
class AdminBillingController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String READ_PLANS = "platform:billing.plan.read";
    private static final String CREATE_PLANS = "platform:billing.plan.create";
    private static final String UPDATE_PLANS = "platform:billing.plan.update";
    private static final String READ_SUBSCRIPTIONS = "platform:billing.subscription.read";
    private static final String UPDATE_SUBSCRIPTIONS = "platform:billing.subscription.update";
    private static final String READ_INVOICES = "platform:billing.invoice.read";
    private static final String CREATE_INVOICES = "platform:billing.invoice.create";
    private static final String UPDATE_INVOICES = "platform:billing.invoice.update";
    private static final String READ_PAYMENTS = "platform:billing.payment.read";
    private static final String CREATE_PAYMENTS = "platform:billing.payment.create";
    private static final String UPDATE_PAYMENTS = "platform:billing.payment.update";

    private final BillingReads reads;
    private final PlanService plans;
    private final SubscriptionService subscriptions;
    private final InvoiceService invoices;
    private final PaymentService payments;
    private final BillingSettings settings;
    private final InvoiceDocuments documents;
    private final RoleService roles;
    private final FeatureFlags features;
    private final CouponService coupons;
    private final OnlinePayments online;

    AdminBillingController(BillingReads reads, PlanService plans, SubscriptionService subscriptions,
            InvoiceService invoices, PaymentService payments, BillingSettings settings, InvoiceDocuments documents,
            RoleService roles, FeatureFlags features, CouponService coupons, OnlinePayments online) {
        this.coupons = coupons;
        this.online = online;
        this.features = features;
        this.reads = reads;
        this.plans = plans;
        this.subscriptions = subscriptions;
        this.invoices = invoices;
        this.payments = payments;
        this.settings = settings;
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

    @RequiresPermission(READ_INVOICES)
    @GetMapping("/summary")
    BillingViews.Summary summary() {
        return new BillingViews.Summary(reads.recentBalances());
    }

    @RequiresPermission(READ_SUBSCRIPTIONS)
    @GetMapping("/teams")
    ListPage<BillingViews.Customer> customers(@RequestParam Map<String, String> asked) {
        var query = ListQuery.of(asked.get("page"), asked.get("pageSize"), asked.get("sort"), "name");
        return reads.customers(Search.of(asked.get("q")), query);
    }

    @RequiresPermission(READ_PLANS)
    @GetMapping("/plans")
    BillingViews.Plans plans() {
        return new BillingViews.Plans(reads.plans());
    }

    @RequiresPermission(CREATE_PLANS)
    @PostMapping(path = "/plans", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.Plan createPlan(@RequestBody BillingInputs.Plan in) {
        return reads.plan(plans.create(me(), in));
    }

    @RequiresPermission(UPDATE_PLANS)
    @PatchMapping(path = "/plans/{planId}", consumes = JSON)
    BillingViews.Plan updatePlan(@PathVariable UUID planId, @RequestBody BillingInputs.Plan in) {
        plans.update(me(), planId, in);
        return reads.plan(planId);
    }

    @RequiresPermission(READ_PLANS)
    @GetMapping("/coupons")
    BillingViews.Coupons coupons() {
        return new BillingViews.Coupons(reads.coupons());
    }

    @RequiresPermission(CREATE_PLANS)
    @PostMapping(path = "/coupons", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.Coupon createCoupon(@RequestBody BillingInputs.Coupon in) {
        return reads.coupon(coupons.create(me(), in));
    }

    @RequiresPermission(UPDATE_PLANS)
    @PatchMapping(path = "/coupons/{couponId}", consumes = JSON)
    BillingViews.Coupon updateCoupon(@PathVariable UUID couponId, @RequestBody BillingInputs.Coupon in) {
        coupons.update(me(), couponId, in);
        return reads.coupon(couponId);
    }

    @RequiresPermission(READ_INVOICES)
    @GetMapping("/credit-notes/{creditNoteId}/pdf")
    ResponseEntity<byte[]> creditNote(@PathVariable UUID creditNoteId,
            @RequestParam(required = false) String language) {
        return Downloads.pdf(documents.of(reads.note(null, creditNoteId), language));
    }

    @RequiresPermission(READ_PAYMENTS)
    @GetMapping("/unapplied")
    BillingViews.UnappliedList unapplied() {
        return new BillingViews.UnappliedList(online.unapplied());
    }

    @RequiresPermission(UPDATE_PAYMENTS)
    @PostMapping("/unapplied/{checkoutId}/return")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void giveBack(@PathVariable UUID checkoutId) {
        online.giveBack(me(), checkoutId);
    }

    @RequiresPermission(READ_SUBSCRIPTIONS)
    @GetMapping("/subscriptions")
    ListPage<BillingViews.Subscription> subscriptions(@RequestParam Map<String, String> asked) {
        var query = ListQuery.of(asked.get("page"), asked.get("pageSize"), asked.get("sort"), "-createdAt", "team",
                "periodEnd");
        return reads.subscriptions(BillingFilters.of(asked, BillingFilters.SUBSCRIPTION_STATUSES, null), query);
    }

    @RequiresPermission(UPDATE_SUBSCRIPTIONS)
    @PostMapping(path = "/subscriptions", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.Subscription subscribe(@RequestBody BillingInputs.Subscribe in) {
        subscriptions.subscribe(me(), in);
        var running = reads.running(in.teamId());
        if (running == null) {
            throw ApiException.of(ErrorCode.CONFLICT, BillingMessage.PLAN_CHANGED_AGAIN);
        }
        return running;
    }

    @RequiresPermission(UPDATE_SUBSCRIPTIONS)
    @PostMapping("/subscriptions/{subscriptionId}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelSubscription(@PathVariable UUID subscriptionId) {
        subscriptions.cancel(me(), subscriptionId);
    }

    @RequiresPermission(READ_INVOICES)
    @GetMapping("/invoices")
    ListPage<BillingViews.Invoice> invoices(@RequestParam Map<String, String> asked) {
        var query = ListQuery.of(asked.get("page"), asked.get("pageSize"), asked.get("sort"), "-createdAt", "number",
                "dueOn", "total", "team");
        return reads.invoices(BillingFilters.of(asked, BillingFilters.INVOICE_STATUSES, null), query);
    }

    // The payments come with an invoice for those who may read payments.
    private BillingViews.InvoiceDetail answer(UUID invoiceId) {
        return reads.invoice(invoiceId, roles.platformPermissions(me()).contains(READ_PAYMENTS));
    }

    @RequiresPermission(CREATE_INVOICES)
    @PostMapping(path = "/invoices", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.InvoiceDetail createInvoice(@RequestBody BillingInputs.Draft in) {
        return answer(invoices.create(me(), in));
    }

    @RequiresPermission(READ_INVOICES)
    @GetMapping("/invoices/{invoiceId}")
    BillingViews.InvoiceDetail invoice(@PathVariable UUID invoiceId) {
        return answer(invoiceId);
    }

    @RequiresPermission(UPDATE_INVOICES)
    @PatchMapping(path = "/invoices/{invoiceId}", consumes = JSON)
    BillingViews.InvoiceDetail updateInvoice(@PathVariable UUID invoiceId, @RequestBody BillingInputs.Draft in) {
        invoices.update(me(), invoiceId, in);
        return answer(invoiceId);
    }

    @RequiresPermission(UPDATE_INVOICES)
    @PostMapping("/invoices/{invoiceId}/issue")
    BillingViews.InvoiceDetail issue(@PathVariable UUID invoiceId) {
        invoices.issue(me(), invoiceId);
        return answer(invoiceId);
    }

    @RequiresPermission(UPDATE_INVOICES)
    @PostMapping("/invoices/{invoiceId}/cancel")
    BillingViews.InvoiceDetail cancelInvoice(@PathVariable UUID invoiceId) {
        invoices.cancel(me(), invoiceId);
        return answer(invoiceId);
    }

    @RequiresPermission(READ_INVOICES)
    @GetMapping("/invoices/{invoiceId}/pdf")
    ResponseEntity<byte[]> pdf(@PathVariable UUID invoiceId, @RequestParam(required = false) String language) {
        return Downloads.pdf(documents.of(reads.invoice(invoiceId, false), language));
    }

    @RequiresPermission(CREATE_PAYMENTS)
    @PostMapping(path = "/invoices/{invoiceId}/payments", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.Payment recordPayment(@PathVariable UUID invoiceId, @RequestBody BillingInputs.Payment in) {
        return reads.payment(payments.record(me(), invoiceId, in));
    }

    @RequiresPermission(READ_PAYMENTS)
    @GetMapping("/payments")
    ListPage<BillingViews.Payment> payments(@RequestParam Map<String, String> asked) {
        var query = ListQuery.of(asked.get("page"), asked.get("pageSize"), asked.get("sort"), "-createdAt", "paidOn",
                "amount", "team");
        return reads.payments(BillingFilters.of(asked, BillingFilters.PAYMENT_STATUSES, null), query, true);
    }

    @RequiresPermission(UPDATE_PAYMENTS)
    @PostMapping(path = "/payments/{paymentId}/settle", consumes = JSON)
    BillingViews.Payment settle(@PathVariable UUID paymentId, @RequestBody BillingInputs.Settle in) {
        if (!"paid".equals(in.status()) && !"failed".equals(in.status())) {
            throw ApiException.field(ErrorCode.VALIDATION_FAILED, "status", BillingMessage.RECEIVED_OR_FAILED);
        }
        payments.settle(me(), paymentId, "paid".equals(in.status()));
        return reads.payment(paymentId);
    }

    @RequiresPermission(UPDATE_PAYMENTS)
    @PostMapping(path = "/payments/{paymentId}/cancel", consumes = JSON)
    BillingViews.Payment cancelPayment(@PathVariable UUID paymentId, @RequestBody BillingInputs.Reason in) {
        payments.cancel(me(), paymentId, in.reason());
        return reads.payment(paymentId);
    }

    @RequiresPermission(UPDATE_PAYMENTS)
    @PostMapping(path = "/payments/{paymentId}/refund", consumes = JSON)
    @ResponseStatus(HttpStatus.CREATED)
    BillingViews.Payment refund(@PathVariable UUID paymentId, @RequestBody BillingInputs.Refund in) {
        var refund = payments.refund(me(), paymentId, in);
        // Once recorded, the provider is asked for money that is to go back through it.
        online.sendRefund(refund);
        return reads.payment(refund);
    }

    @RequiresPermission("platform:settings.settings.read")
    @GetMapping("/settings")
    BillingViews.Settings settings() {
        return answerSettings(settings.get());
    }

    @RequiresPermission("platform:settings.settings.update")
    @PutMapping(path = "/settings", consumes = JSON)
    BillingViews.Settings saveSettings(@RequestBody BillingInputs.Settings in) {
        return answerSettings(settings.save(me(), in));
    }

    // With what is set up for taking money online, which is not changed here.
    private BillingViews.Settings answerSettings(BillingInputs.Settings s) {
        return new BillingViews.Settings(s.currency(), s.dueDays(), s.tax(), s.seller(), s.freeLimits(),
                online.setUp());
    }
}
