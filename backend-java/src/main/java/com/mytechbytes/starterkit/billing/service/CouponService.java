package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.entity.Coupon;
import com.mytechbytes.starterkit.billing.entity.Plan;
import com.mytechbytes.starterkit.billing.entity.Subscription;
import com.mytechbytes.starterkit.billing.repository.CouponRepository;
import com.mytechbytes.starterkit.billing.repository.SubscriptionRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Coupons: making them, and taking one up with a subscription. What a coupon takes off is agreed when it is used. */
@Service
@Transactional
public class CouponService {

    private static final Pattern CODE = Pattern.compile("[A-Z0-9][A-Z0-9-]{1,29}");
    private static final int MOST_PERIODS = 120;
    private static final int MOST_USES = 100_000;

    private final CouponRepository coupons;
    private final SubscriptionRepository subscriptions;
    private final BillingRecords records;
    private final Permissions permissions;
    private final Clock clock;

    CouponService(CouponRepository coupons, SubscriptionRepository subscriptions, BillingRecords records,
            Permissions permissions, Clock clock) {
        this.coupons = coupons;
        this.subscriptions = subscriptions;
        this.records = records;
        this.permissions = permissions;
        this.clock = clock;
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    // What can be changed of a coupon once it is made, checked.
    private static String offered(BillingInputs.Coupon in, LinkedHashMap<String, Text> problems) {
        var description = Checks.trimmed(in.description());
        if (Checks.longerThan(description, 200)) {
            problems.put("description", BillingSettings.atMost(200));
        }
        if (in.maxUses() != null && (in.maxUses() < 1 || in.maxUses() > MOST_USES)) {
            problems.put("maxUses", Text.of(BillingMessage.NUMBER_ONE_TO, java.util.Map.of("x", "100,000")));
        }
        return description;
    }

    public UUID create(UUID by, BillingInputs.Coupon in) {
        permissions.require(by, "platform:billing.plan.create");
        var until = Checks.day("validUntil", in.validUntil());
        var problems = new LinkedHashMap<String, Text>();
        var description = offered(in, problems);
        var code = Checks.trimmed(in.code()).toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            problems.put("code", Text.of(BillingMessage.COUPON_FORM));
        }
        var share = in.percentBps() != 0;
        if (share == (in.amountMinor() != 0)) {
            problems.put("percentBps", Text.of(BillingMessage.PERCENT_OR_AMOUNT));
        } else if (share) {
            if (in.percentBps() < 1 || in.percentBps() > 10_000) {
                problems.put("percentBps", Text.of(Message.PERCENT_RANGE));
            }
        } else {
            if (in.amountMinor() < 1 || in.amountMinor() > Money.MOST) {
                problems.put("amountMinor", Text.of(BillingMessage.AMOUNT_ABOVE_ZERO));
            }
            if (Money.currency(in.currency()).isEmpty()) {
                problems.put("currency", Text.of(BillingMessage.CHOOSE_CURRENCY));
            }
        }
        if (in.periods() != null && (in.periods() < 1 || in.periods() > MOST_PERIODS)) {
            problems.put("periods", Text.of(BillingMessage.NUMBER_ONE_TO, java.util.Map.of("x", MOST_PERIODS)));
        }
        if (until != null && until.isBefore(today())) {
            problems.put("validUntil", Text.of(BillingMessage.DAY_FROM_TODAY));
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        // Two making the same code at once are settled by the database.
        if (coupons.existsByCode(code)) {
            throw Checks.field("code", BillingMessage.COUPON_CODE_TAKEN);
        }
        var coupon = new Coupon(Ids.next(), code,
                new Coupon.Terms(share ? in.percentBps() : null, share ? null : in.amountMinor(),
                        share ? null : in.currency(), in.periods()),
                clock.instant());
        coupon.offer(description, in.maxUses(), until, in.active());
        coupons.save(coupon);
        records.record("billing.coupon_created", "coupon", coupon.id(), null, "code", code);
        return coupon.id();
    }

    public void update(UUID by, UUID id, BillingInputs.Coupon in) {
        permissions.require(by, "platform:billing.plan.update");
        var until = Checks.day("validUntil", in.validUntil());
        var problems = new LinkedHashMap<String, Text>();
        var description = offered(in, problems);
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        var coupon = coupons.findById(id).orElseThrow(ApiException::notFound);
        coupon.offer(description, in.maxUses(), until, in.active());
        records.record("billing.coupon_updated", "coupon", id, null, "code", coupon.code(), "active", in.active());
    }

    /** Takes a coupon up for a new subscription, or says why it cannot be. */
    void redeem(String code, Plan plan, Subscription into) {
        var coupon = coupons.held(code.strip().toUpperCase(Locale.ROOT)).filter(Coupon::active)
                .orElseThrow(() -> Checks.field("couponCode", BillingMessage.NO_SUCH_COUPON));
        if (coupon.validUntil() != null && coupon.validUntil().isBefore(today())) {
            throw Checks.field("couponCode", BillingMessage.COUPON_EXPIRED);
        }
        if (coupon.maxUses() != null && subscriptions.countByCouponId(coupon.id()) >= coupon.maxUses()) {
            throw Checks.field("couponCode", BillingMessage.COUPON_USED_UP);
        }
        if (plan.priceMinor() == 0) {
            throw Checks.field("couponCode", BillingMessage.PLAN_FREE_ALREADY);
        }
        if (coupon.amountMinor() > 0 && !coupon.currency().equals(plan.currency())) {
            throw ApiException.field("couponCode", BillingMessage.COUPON_CURRENCY, java.util.Map.of("x", coupon.currency()));
        }
        into.discountBy(coupon);
    }

    /** What a subscription's coupon takes off its next invoice. */
    static long discount(Subscription subscription) {
        if (subscription.couponCode().isEmpty()
                || subscription.discountLeft() != null && subscription.discountLeft() == 0) {
            return 0;
        }
        if (subscription.discountBps() > 0) {
            // The same share, rounded the same way as tax.
            return Money.tax(subscription.priceMinor(), subscription.discountBps());
        }
        return Math.min(subscription.discountMinor(), subscription.priceMinor());
    }
}
