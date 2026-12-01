package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import com.mytechbytes.starterkit.billing.service.BillingRun;
import com.mytechbytes.starterkit.billing.service.OnlinePayments;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import tools.jackson.databind.JsonNode;

/** Money taken online, saved cards, trials, coupons, credit notes, GST and what plans limit. */
class BillingPaymentsModuleTest extends IntegrationTest {

    @BeforeEach
    void onlyWhereItIs() {
        needs("billing");
    }

    @Autowired
    private OnlinePayments online;

    @Autowired
    private BillingRun run;

    private final FakeRazorpay razorpay = FakeRazorpay.shared();

    private static Map<String, Object> object(Object... pairs) {
        var values = new LinkedHashMap<String, Object>();
        for (var i = 0; i < pairs.length; i += 2) {
            values.put((String) pairs[i], pairs[i + 1]);
        }
        return values;
    }

    private String body(Object... pairs) {
        return json.writeValueAsString(object(pairs));
    }

    private static HttpResponse<String> call(Person person, String method, String path, String body) {
        return person.browser().send(method, "/api/v1" + path, body);
    }

    private JsonNode answer(int status, HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return response.body().startsWith("{") ? body(response) : null;
    }

    private Person administrator(String name) {
        var person = Person.join(this, name);
        jdbc.update("UPDATE user_roles SET role_id = (SELECT id FROM roles WHERE key = 'super_admin') "
                + "WHERE user_id = ?", person.id());
        return person;
    }

    private String team(Person owner) {
        return answer(201, call(owner, "POST", "/teams", body("name", "Paying " + UUID.randomUUID())))
                .path("id").asString();
    }

    private String plan(Person admin, long price, String currency, int trialDays, Map<String, Integer> limits) {
        var code = "p-" + UUID.randomUUID().toString().substring(0, 12);
        return answer(201, call(admin, "POST", "/admin/billing/plans", body("code", code, "name", "Plan " + price,
                "priceMinor", price, "currency", currency, "interval", "month", "features", List.of(), "active", true,
                "trialDays", trialDays, "limits", limits))).path("id").asString();
    }

    private String plan(Person admin, long price) {
        return plan(admin, price, "INR", 0, Map.of());
    }

    private JsonNode subscribe(Person admin, String team, String plan, Object... more) {
        var all = object("teamId", team, "planId", plan);
        all.putAll(object(more));
        return answer(201, call(admin, "POST", "/admin/billing/subscriptions", json.writeValueAsString(all)));
    }

    private JsonNode invoices(Person admin, String team) {
        return answer(200, call(admin, "GET", "/admin/billing/invoices?teamId=" + team + "&sort=number", null))
                .path("items");
    }

    private JsonNode invoice(Person admin, String id) {
        return answer(200, call(admin, "GET", "/admin/billing/invoices/" + id, null));
    }

    private String latest(Person admin, String team) {
        return answer(200, call(admin, "GET", "/admin/billing/invoices?teamId=" + team + "&sort=-createdAt", null))
                .path("items").get(0).path("id").asString();
    }

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    private String cash(long amount) {
        return body("amountMinor", amount, "currency", "INR", "paidOn", today(), "status", "paid", "idempotencyKey",
                UUID.randomUUID());
    }

    /** News as the provider posts it: no cookies and no origin, only the signature. */
    private HttpResponse<String> news(String event, Map<String, Object> payload, String signature) {
        var sent = body("entity", "event", "event", event, "payload", payload);
        try {
            return send("POST", "/api/v1/billing/razorpay/callback", sent, "Content-Type", "application/json",
                    "X-Razorpay-Signature", signature == null ? FakeRazorpay.sign(sent) : signature);
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> paidNews(String linkId, String payment, long amount) {
        return object("payment_link", object("entity", object("id", linkId, "reference_id",
                        razorpay.links.get(linkId).reference)),
                "payment", object("entity", object("id", payment, "amount", amount, "currency",
                        razorpay.links.get(linkId).currency, "status", "captured")));
    }

    private static <T> List<T> together(int times, Supplier<T> work) throws Exception {
        try (var threads = Executors.newFixedThreadPool(times)) {
            var tasks = new ArrayList<Callable<T>>();
            for (var i = 0; i < times; i++) {
                tasks.add(work::get);
            }
            var out = new ArrayList<T>();
            for (var done : threads.invokeAll(tasks)) {
                out.add(done.get());
            }
            return out;
        }
    }

    private static String linkOf(JsonNode started) {
        var url = started.path("url").asString();
        return url.substring(url.lastIndexOf('/') + 1);
    }

    /** Everything that waits for the worker is made due, and done. */
    private void work() {
        jdbc.update("UPDATE checkouts SET check_at = now() - interval '1 second' WHERE status IN "
                + "('creating', 'open', 'returning') OR cancel_wanted");
        jdbc.update("UPDATE payment_methods SET check_at = now() - interval '1 second' WHERE check_at IS NOT NULL");
        jdbc.update("UPDATE payments SET check_at = now() - interval '1 second' WHERE check_at IS NOT NULL "
                + "AND status = 'pending'");
        online.reconcile();
    }

    @Test
    void takesAPaymentOnlineOnceHoweverOftenItIsReported() throws Exception {
        var admin = administrator("Online");
        var owner = Person.join(this, "Payer");
        var team = team(owner);
        subscribe(admin, team, plan(admin, 49900));
        var id = latest(admin, team);
        var mine = "/teams/" + team + "/billing/invoices/" + id;
        assertThat(answer(200, call(owner, "GET", mine, null)).path("payable").asBoolean()).isTrue();

        var started = answer(201, call(owner, "POST", mine + "/pay", null));
        // A page still good is used again.
        assertThat(answer(201, call(owner, "POST", mine + "/pay", null)).path("url").asString())
                .isEqualTo(started.path("url").asString());
        var link = linkOf(started);
        assertThat(razorpay.links.get(link).amount).isEqualTo(49900);
        var checkout = "/teams/" + team + "/billing/checkouts/" + started.path("checkoutId").asString() + "/check";
        assertThat(answer(200, call(owner, "POST", checkout, null)).path("status").asString()).isEqualTo("open");

        var payment = razorpay.pay(link, 49900);
        var told = paidNews(link, payment, 49900);
        answer(400, news("payment_link.paid", told, "00ff"));
        answer(404, send("POST", "/api/v1/billing/other/callback", "{}", "Content-Type", "application/json",
                "X-Requested-With", "test", "Origin", ORIGIN));
        var statuses = together(6, () -> news("payment_link.paid", told, null).statusCode());
        assertThat(statuses).containsOnly(204);
        var paid = invoice(admin, id);
        assertThat(paid.path("status").asString()).isEqualTo("paid");
        assertThat(paid.path("payments").size()).isEqualTo(1);
        assertThat(paid.path("payments").get(0).path("provider").asString()).isEqualTo("razorpay");
        assertThat(answer(200, call(owner, "POST", checkout, null)).path("status").asString()).isEqualTo("paid");
        answer(409, call(owner, "POST", mine + "/pay", null));
        // Money taken online is refunded, never struck out.
        var record = paid.path("payments").get(0).path("id").asString();
        answer(409, call(admin, "POST", "/admin/billing/payments/" + record + "/cancel", body("reason", "no")));

        // A refund goes through the provider, which here takes its time.
        razorpay.refunding = "pending";
        try {
            var refund = answer(201, call(admin, "POST", "/admin/billing/payments/" + record + "/refund",
                    body("amountMinor", 10000, "paidOn", today(), "idempotencyKey", UUID.randomUUID())));
            assertThat(refund.path("status").asString()).isEqualTo("pending");
            assertThat(invoice(admin, id).path("refundedMinor").asLong()).isZero();
            var asked = razorpay.refundsOf(payment);
            assertThat(asked).hasSize(1);
            var processed = new LinkedHashMap<>(asked.getFirst());
            processed.put("status", "processed");
            answer(204, news("refund.processed", object("refund", object("entity", processed)), null));
            answer(204, news("refund.processed", object("refund", object("entity", processed)), null));
            assertThat(invoice(admin, id).path("refundedMinor").asLong()).isEqualTo(10000);
            assertThat(razorpay.refundsOf(payment)).hasSize(1);
        } finally {
            razorpay.refunding = "processed";
        }
        assertThatThrownBy(() -> jdbc.update("DELETE FROM checkouts WHERE invoice_id = CAST(? AS uuid)", id))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void hearsOfMoneyItWasNotToldOfAndGivesBackWhatFitsNowhere() {
        var admin = administrator("Reconciler");
        var owner = Person.join(this, "Quiet");
        var team = team(owner);
        subscribe(admin, team, plan(admin, 20000));
        var id = latest(admin, team);
        var link = linkOf(answer(201, call(owner, "POST", "/teams/" + team + "/billing/invoices/" + id + "/pay",
                null)));
        // No news arrives: the worker asks.
        razorpay.pay(link, 20000);
        work();
        assertThat(invoice(admin, id).path("status").asString()).isEqualTo("paid");

        // Paid in cash while a page was open, and then on the page too.
        var other = team(owner);
        subscribe(admin, other, plan(admin, 30000));
        var second = latest(admin, other);
        var page = linkOf(answer(201, call(owner, "POST",
                "/teams/" + other + "/billing/invoices/" + second + "/pay", null)));
        answer(201, call(admin, "POST", "/admin/billing/invoices/" + second + "/payments", cash(30000)));
        var payment = razorpay.pay(page, 30000);
        answer(204, news("payment_link.paid", paidNews(page, payment, 30000), null));
        var aside = answer(200, call(admin, "GET", "/admin/billing/unapplied", null)).path("items");
        var found = java.util.stream.StreamSupport.stream(aside.spliterator(), false)
                .filter(item -> item.path("invoiceId").asString().equals(second)).findFirst().orElseThrow();
        assertThat(found.path("note").asString()).isEqualTo("less than this was owed on the invoice");
        assertThat(invoice(admin, second).path("payments").size()).isEqualTo(1);
        var back = "/admin/billing/unapplied/" + found.path("id").asString() + "/return";
        answer(204, call(admin, "POST", back, null));
        answer(409, call(admin, "POST", back, null));
        assertThat(razorpay.refundsOf(payment)).hasSize(1);

        // A page that can no longer be paid is withdrawn.
        var third = team(owner);
        subscribe(admin, third, plan(admin, 40000));
        var unpaid = latest(admin, third);
        var stale = linkOf(answer(201, call(owner, "POST",
                "/teams/" + third + "/billing/invoices/" + unpaid + "/pay", null)));
        answer(200, call(admin, "POST", "/admin/billing/invoices/" + unpaid + "/cancel", null));
        work();
        work();
        assertThat(razorpay.links.get(stale).status).isEqualTo("cancelled");

        // While the provider is away nothing is lost, and the payer is told.
        var fourth = team(owner);
        subscribe(admin, fourth, plan(admin, 50000));
        var waiting = latest(admin, fourth);
        razorpay.away = true;
        try {
            var refused = answer(502, call(owner, "POST",
                    "/teams/" + fourth + "/billing/invoices/" + waiting + "/pay", null));
            assertThat(refused.path("error").path("code").asString()).isEqualTo("provider_unavailable");
        } finally {
            razorpay.away = false;
        }
        answer(201, call(owner, "POST", "/teams/" + fourth + "/billing/invoices/" + waiting + "/pay", null));
    }

    @Test
    void chargesASavedCardForThePlanAndNoMoreThanItsLimit() {
        var admin = administrator("Charger");
        var owner = Person.join(this, "Saver");
        var team = team(owner);
        var at = "/teams/" + team + "/billing/autopay";
        assertThat(answer(200, call(owner, "GET", at, null)).path("available").asBoolean()).isTrue();
        answer(422, call(owner, "POST", at, body("contact", "12", "maxAmountMinor", 1)));
        var url = answer(201, call(owner, "POST", at, body("contact", "+91 98765 43210", "maxAmountMinor", 100000)))
                .path("url").asString();
        var proof = razorpay.saveCard(url.substring(url.lastIndexOf('/') + 1));
        work();
        work();
        var saved = answer(200, call(owner, "GET", at, null));
        assertThat(saved.path("active").path("label").asString()).isEqualTo("Visa •••• 1111");
        // The rupee that proved the card goes back, once.
        assertThat(razorpay.refundsOf(proof)).hasSize(1);

        var charged = razorpay.charges.get();
        subscribe(admin, team, plan(admin, 70000));
        var id = latest(admin, team);
        // While the card is being charged, the invoice is not paid another way.
        answer(409, call(owner, "POST", "/teams/" + team + "/billing/invoices/" + id + "/pay", null));
        work();
        work();
        assertThat(invoice(admin, id).path("status").asString()).isEqualTo("paid");
        assertThat(razorpay.charges.get()).isEqualTo(charged + 1);

        // Over the limit, nothing is charged.
        subscribe(admin, team, plan(admin, 200000));
        var large = latest(admin, team);
        work();
        assertThat(invoice(admin, large).path("paidMinor").asLong()).isZero();

        // Declined, it is tried three times in all.
        razorpay.charging = "failed";
        try {
            var other = team(owner);
            var their = "/teams/" + other + "/billing/autopay";
            var second = answer(201, call(owner, "POST", their,
                    body("contact", "9876543210", "maxAmountMinor", 100000))).path("url").asString();
            razorpay.saveCard(second.substring(second.lastIndexOf('/') + 1));
            work();
            subscribe(admin, other, plan(admin, 60000));
            var declined = latest(admin, other);
            var before = razorpay.charges.get();
            for (var i = 0; i < 6; i++) {
                work();
            }
            assertThat(razorpay.charges.get()).isEqualTo(before + 3);
            assertThat(invoice(admin, declined).path("paidMinor").asLong()).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? "
                    + "AND event_type = 'billing.autopay_failed'", Integer.class, owner.id())).isEqualTo(3);
        } finally {
            razorpay.charging = "captured";
        }

        answer(204, call(owner, "DELETE", at, null));
        work();
        assertThat(answer(200, call(owner, "GET", at, null)).path("active").isNull()).isTrue();
        assertThat(razorpay.forgotten).isNotEmpty();
        answer(409, call(owner, "DELETE", at, null));
    }

    @Test
    void beginsWithOneFreeTrialAndTakesCouponsOff() throws Exception {
        var admin = administrator("Giver");
        var owner = Person.join(this, "Trying");
        var team = team(owner);
        var trial = plan(admin, 50000, "INR", 14, Map.of());
        var started = subscribe(admin, team, trial);
        var ends = LocalDate.now(ZoneOffset.UTC).plusDays(14);
        assertThat(started.path("trialEndsOn").asString()).isEqualTo(ends.toString());
        assertThat(invoices(admin, team).size()).isZero();
        // Told once, a few days before.
        jdbc.update("UPDATE subscriptions SET trial_ends_on = current_date + 2, period_end = current_date + 2, "
                + "started_on = current_date + 2, period_start = current_date - 12 WHERE team_id = CAST(? AS uuid)",
                team);
        run.run();
        run.run();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ? "
                + "AND event_type = 'billing.trial_ending'", Integer.class, owner.id())).isEqualTo(1);
        jdbc.update("UPDATE subscriptions SET trial_ends_on = current_date, period_end = current_date, "
                + "started_on = current_date, period_start = current_date - 14 WHERE team_id = CAST(? AS uuid)", team);
        run.run();
        assertThat(invoices(admin, team).get(0).path("totalMinor").asLong()).isEqualTo(50000);
        // One trial: another plan with one is billed at once.
        subscribe(admin, team, plan(admin, 60000, "INR", 14, Map.of()));
        assertThat(answer(200, call(owner, "GET", "/teams/" + team + "/billing", null)).path("subscription")
                .path("trialEndsOn").isNull()).isTrue();

        var code = "HALF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        answer(422, call(admin, "POST", "/admin/billing/coupons", body("code", "x", "percentBps", 10, "amountMinor",
                5, "currency", "INR", "active", true)));
        var coupon = answer(201, call(admin, "POST", "/admin/billing/coupons", body("code", code.toLowerCase(),
                "percentBps", 5000, "periods", 1, "maxUses", 1, "active", true)));
        assertThat(coupon.path("code").asString()).isEqualTo(code);
        var price = plan(admin, 50000);
        var teams = new ArrayList<String>();
        for (var i = 0; i < 4; i++) {
            teams.add(team(owner));
        }
        var next = new java.util.concurrent.atomic.AtomicInteger();
        // Its last use goes to one of those asking at once.
        var statuses = together(4, () -> call(admin, "POST", "/admin/billing/subscriptions",
                body("teamId", teams.get(next.getAndIncrement()), "planId", price, "couponCode", code)).statusCode());
        assertThat(statuses.stream().sorted()).containsExactly(201, 422, 422, 422);
        var winner = teams.stream().filter(t -> invoices(admin, t).size() == 1).findFirst().orElseThrow();
        var first = invoices(admin, winner).get(0);
        assertThat(first.path("discountMinor").asLong()).isEqualTo(25000);
        assertThat(first.path("totalMinor").asLong()).isEqualTo(25000);
        assertThat(first.path("discountLabel").asString()).isEqualTo("Coupon " + code);
        // As if its first period, which is billed, had come before the one that now begins.
        jdbc.update("UPDATE subscriptions SET period_start = current_date - 62, period_end = current_date - 31, "
                + "started_on = current_date - 62 WHERE team_id = CAST(? AS uuid) AND status = 'active'", winner);
        run.run();
        assertThat(invoices(admin, winner).get(1).path("totalMinor").asLong()).isEqualTo(50000);
    }

    @Test
    void takesBackWhatAReplacedPlanDidNotUse() {
        var admin = administrator("Crediting");
        var owner = Person.join(this, "Changer");
        var team = team(owner);
        var large = plan(admin, 60000);
        var small = plan(admin, 20000);
        // Unpaid, and changed the same day: it is simply no longer owed.
        subscribe(admin, team, large);
        var first = latest(admin, team);
        subscribe(admin, team, small);
        var old = invoice(admin, first);
        assertThat(old.path("status").asString()).isEqualTo("paid");
        assertThat(old.path("creditedMinor").asLong()).isEqualTo(60000);
        var note = old.path("creditNotes").get(0);
        assertThat(note.path("number").asString()).matches("CN-\\d{4}-\\d{6}");
        assertThat(note.path("forgivenMinor").asLong()).isEqualTo(60000);
        answer(409, call(admin, "POST", "/admin/billing/invoices/" + first + "/cancel", null));

        // Paid, and changed to a dearer plan: the money becomes credit and goes to the new invoice.
        var second = latest(admin, team);
        var payment = answer(201, call(admin, "POST", "/admin/billing/invoices/" + second + "/payments",
                cash(20000))).path("id").asString();
        subscribe(admin, team, large);
        var dearer = invoice(admin, latest(admin, team));
        assertThat(dearer.path("creditedMinor").asLong()).isEqualTo(20000);
        assertThat(dearer.path("outstandingMinor").asLong()).isEqualTo(40000);
        assertThat(dearer.path("status").asString()).isEqualTo("partially_paid");
        assertThat(dearer.path("appliedCredit").size()).isEqualTo(1);
        // Money that became credit cannot also be given back, nor its record withdrawn.
        var refused = answer(422, call(admin, "POST", "/admin/billing/payments/" + payment + "/refund",
                body("amountMinor", 1, "paidOn", today(), "idempotencyKey", UUID.randomUUID())));
        assertThat(refused.path("error").path("message").asString()).contains("become the team's credit");
        answer(409, call(admin, "POST", "/admin/billing/payments/" + payment + "/cancel", body("reason", "wrong")));
        // Cancelling the invoice that took the credit gives it back.
        answer(200, call(admin, "POST", "/admin/billing/invoices/" + dearer.path("id").asString() + "/cancel", null));
        var summary = answer(200, call(owner, "GET", "/teams/" + team + "/billing", null));
        assertThat(summary.path("credit").get(0).path("amountMinor").asLong()).isEqualTo(20000);

        var noteId = note.path("id").asString();
        var file = call(owner, "GET", "/teams/" + team + "/billing/credit-notes/" + noteId + "/pdf?language=hi", null);
        assertThat(file.statusCode()).isEqualTo(200);
        assertThat(file.body()).startsWith("%PDF-");
        answer(200, call(admin, "GET", "/admin/billing/credit-notes/" + noteId + "/pdf", null));
        answer(404, call(owner, "GET", "/teams/" + team(owner) + "/billing/credit-notes/" + noteId + "/pdf", null));
        assertThatThrownBy(() -> jdbc.update("UPDATE credit_notes SET reason = 'other' WHERE id = CAST(? AS uuid)",
                noteId)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void worksOutGstByWhereTheBuyerIs() {
        var admin = administrator("Taxing");
        var owner = Person.join(this, "Taxed");
        var team = team(owner);
        var at = "/teams/" + team + "/billing/details";
        var before = json.writeValueAsString(withoutOnline(answer(200,
                call(admin, "GET", "/admin/billing/settings", null))));
        try {
            answer(422, call(admin, "PUT", "/admin/billing/settings", body("currency", "INR", "dueDays", 7, "tax",
                    object("label", "", "rateBps", 1800, "mode", "gst"), "seller", object("name", "Seller"),
                    "freeLimits", Map.of())));
            answer(200, call(admin, "PUT", "/admin/billing/settings", body("currency", "INR", "dueDays", 7, "tax",
                    object("label", "", "rateBps", 1800, "mode", "gst", "sac", "998314", "exportNote",
                            "Supplied for export."),
                    "seller", object("name", "Seller", "state", "29"), "freeLimits", Map.of())));
            assertThat(answer(200, call(owner, "GET", "/billing/states", null)).path("items").size()).isEqualTo(37);
            answer(422, call(owner, "PUT", at, body("country", "IN", "state", "29", "taxId", "27AAPFU0939F1ZV")));
            answer(200, call(owner, "PUT", at, body("legalName", "Acme Private Limited", "country", "in", "state",
                    "29", "taxId", "29aapfu0939f1zv")));
            var plan = plan(admin, 10000);
            subscribe(admin, team, plan);
            var here = invoice(admin, latest(admin, team));
            assertThat(here.path("totalMinor").asLong()).isEqualTo(11800);
            assertThat(here.path("taxLines").toString()).contains("CGST", "SGST").doesNotContain("IGST");
            assertThat(here.path("placeOfSupply").asString()).isEqualTo("29 Karnataka");
            assertThat(here.path("billedTo").path("name").asString()).isEqualTo("Acme Private Limited");
            assertThat(here.path("billedTo").path("taxId").asString()).isEqualTo("29AAPFU0939F1ZV");

            answer(200, call(owner, "PUT", at, body("country", "IN", "state", "27")));
            var away = answer(201, call(admin, "POST", "/admin/billing/invoices", body("teamId", team, "currency",
                    "INR", "items", List.of(object("description", "Work", "quantity", 1, "unitAmountMinor", 10000)),
                    "taxRateBps", 1800)));
            assertThat(away.path("taxLines").toString()).contains("IGST").doesNotContain("CGST");

            // Abroad, the tax goes when it is issued, with the note that says why.
            answer(200, call(owner, "PUT", at, body("country", "GB")));
            var abroad = answer(200, call(admin, "POST",
                    "/admin/billing/invoices/" + away.path("id").asString() + "/issue", null));
            assertThat(abroad.path("totalMinor").asLong()).isEqualTo(10000);
            assertThat(abroad.path("taxRateBps").asInt()).isZero();
            assertThat(abroad.path("taxNote").asString()).isEqualTo("Supplied for export.");
            // What was issued keeps what it said.
            assertThat(invoice(admin, here.path("id").asString()).path("totalMinor").asLong()).isEqualTo(11800);
        } finally {
            answer(200, call(admin, "PUT", "/admin/billing/settings", before));
        }
    }

    private Map<?, ?> withoutOnline(JsonNode settings) {
        var all = json.readValue(settings.toString(), LinkedHashMap.class);
        all.remove("online");
        return all;
    }

    @Test
    void holdsATeamToWhatItsPlanAllows() throws Exception {
        var admin = administrator("Limiter");
        var owner = Person.join(this, "Limited");
        var team = team(owner);
        answer(422, call(admin, "POST", "/admin/billing/plans", body("code", "bad-limits", "name", "Bad",
                "priceMinor", 1, "currency", "INR", "interval", "month", "active", true, "limits",
                Map.of("members", 0))));
        // A key to count requests of, where there are keys.
        var keys = builtWith("integrations");
        var secret = keys ? answer(201, call(owner, "POST", "/teams/" + team + "/api-keys", body("name", "Counter",
                "permissions", List.of("team:members.member.read"), "expiresInDays", 1, "currentPassword",
                Person.PASSWORD))).path("secret").asString() : "";
        subscribe(admin, team, plan(admin, 0, "INR", 0,
                Map.of("members", 1, "apiKeys", 1, "webhooks", 0, "roles", 0, "storageMb", 0, "apiRequests", 2)));
        var role = jdbc.queryForObject("SELECT id FROM roles WHERE key = 'member'", UUID.class);
        var full = answer(409, call(owner, "POST", "/teams/" + team + "/invitations",
                body("email", "more-" + UUID.randomUUID() + "@example.com", "roleId", role, "expiresInDays", 7)));
        assertThat(full.path("error").path("message").asString()).contains("no room for another member");
        if (keys) {
            answer(409, call(owner, "POST", "/teams/" + team + "/api-keys", body("name", "Second", "permissions",
                    List.of(), "expiresInDays", 1, "currentPassword", Person.PASSWORD)));
            answer(409, call(owner, "POST", "/teams/" + team + "/webhooks", body("url", "https://hooks.example.com/x",
                    "events", List.of("team.updated"), "currentPassword", Person.PASSWORD)));
        }
        answer(409, call(owner, "POST", "/teams/" + team + "/roles",
                body("name", "Extra", "description", "", "permissions", List.of())));

        // What a plan says of requests made with keys, and that with billing off nothing is limited.
        if (!keys) {
            return;
        }
        var key = new String[] {"Authorization", "Bearer " + secret};
        var members = "/api/v1/teams/" + team + "/members";
        assertThat(send("GET", members, null, key).statusCode()).isEqualTo(200);
        assertThat(send("GET", members, null, key).statusCode()).isEqualTo(200);
        var over = send("GET", members, null, key);
        assertThat(over.statusCode()).isEqualTo(429);
        assertThat(body(over).path("error").path("code").asString()).isEqualTo("plan_limit");
        assertThat(over.headers().firstValue("Retry-After")).isPresent();
        var usage = answer(200, call(owner, "GET", "/teams/" + team + "/billing", null)).path("usage");
        assertThat(usage.toString()).contains("\"what\":\"apiRequests\",\"used\":2,\"limit\":2")
                .contains("\"what\":\"members\",\"used\":1,\"limit\":1");
        // With billing off, nothing is limited.
        try {
            answer(200, call(admin, "PATCH", "/admin/features/billing", body("enabled", false)));
            assertThat(send("GET", members, null, key).statusCode()).isEqualTo(200);
        } finally {
            answer(200, call(admin, "PATCH", "/admin/features/billing", body("enabled", true)));
        }
    }
}
