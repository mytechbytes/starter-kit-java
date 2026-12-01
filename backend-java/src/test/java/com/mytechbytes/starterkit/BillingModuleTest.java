package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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

import com.mytechbytes.starterkit.billing.service.BillingReads;
import com.mytechbytes.starterkit.billing.service.BillingRun;
import com.mytechbytes.starterkit.billing.service.InvoiceDocuments;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import tools.jackson.databind.JsonNode;

/** Money: plans, invoices, payments and refunds, alone and all at once, and what time brings. */
class BillingModuleTest extends IntegrationTest {

    @BeforeEach
    void onlyWhereItIs() {
        needs("billing");
    }

    @Autowired
    private BillingRun run;

    @Autowired
    private BillingReads reads;

    @Autowired
    private InvoiceDocuments documents;

    private String body(Object... pairs) {
        var values = new LinkedHashMap<String, Object>();
        for (var i = 0; i < pairs.length; i += 2) {
            values.put((String) pairs[i], pairs[i + 1]);
        }
        return json.writeValueAsString(values);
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
        return answer(201, call(owner, "POST", "/teams", body("name", "Billed " + UUID.randomUUID())))
                .path("id").asString();
    }

    private String plan(Person admin, long price) {
        var code = "p-" + UUID.randomUUID().toString().substring(0, 12);
        return answer(201, call(admin, "POST", "/admin/billing/plans", body("code", code, "name", "Team",
                "priceMinor", price, "currency", "USD", "interval", "month", "features", List.of(), "active", true)))
                .path("id").asString();
    }

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    private JsonNode invoicesOf(Person admin, String team) {
        return answer(200, call(admin, "GET", "/admin/billing/invoices?teamId=" + team + "&sort=createdAt", null))
                .path("items");
    }

    /** A team on a plan of 49.00, with its first invoice. */
    private String billed(Person admin, String team) {
        answer(201, call(admin, "POST", "/admin/billing/subscriptions",
                body("teamId", team, "planId", plan(admin, 4900))));
        return invoicesOf(admin, team).get(0).path("id").asString();
    }

    private String cash(long amount, UUID key) {
        return body("amountMinor", amount, "currency", "USD", "paidOn", today(), "status", "paid", "idempotencyKey",
                key);
    }

    private String refunding(long amount, UUID key) {
        return body("amountMinor", amount, "paidOn", today(), "idempotencyKey", key);
    }

    private HttpResponse<String> pay(Person admin, String invoice, String payment) {
        return call(admin, "POST", "/admin/billing/invoices/" + invoice + "/payments", payment);
    }

    private void standing(Person admin, String invoice, String status, long paid, long refunded, long owed) {
        var found = answer(200, call(admin, "GET", "/admin/billing/invoices/" + invoice, null));
        assertThat(List.of(found.path("status").asString(), found.path("paidMinor").asLong(),
                found.path("refundedMinor").asLong(), found.path("outstandingMinor").asLong()))
                .isEqualTo(List.of(status, paid, refunded, owed));
    }

    /** Does the same thing many times at the same moment, and says how each went, in order. */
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

    @Test
    void goesFromAPlanToPaymentAndRefund() {
        var admin = administrator("Bursar");
        var owner = Person.join(this, "Customer");
        var team = team(owner);
        var invoice = billed(admin, team);

        var first = answer(200, call(owner, "GET", "/teams/" + team + "/billing/invoices/" + invoice, null));
        assertThat(first.path("number").asString()).matches("INV-\\d{4}-\\d{6}");
        assertThat(first.path("totalMinor").asLong()).isEqualTo(4900);
        assertThat(first.path("billedTo").path("email").asString()).isEqualTo(owner.email());
        assertThat(first.path("items").get(0).path("description").asString()).startsWith("Team plan, ");
        mailbox.find(dispatcher, owner.email(), "(/billing/invoices/" + invoice + ")");

        // More than is owed, the wrong currency, and what is awaited counts against what is left.
        var refused = answer(422, pay(admin, invoice, cash(4901, UUID.randomUUID())));
        assertThat(refused.path("error").path("fields").path("amountMinor").asString()).contains("USD 49.00");
        answer(422, pay(admin, invoice, body("amountMinor", 1, "currency", "EUR", "paidOn", today(), "status",
                "paid", "idempotencyKey", UUID.randomUUID())));
        var awaited = answer(201, pay(admin, invoice, body("amountMinor", 900, "currency", "USD", "paidOn", today(),
                "status", "pending", "idempotencyKey", UUID.randomUUID()))).path("id").asString();
        answer(422, pay(admin, invoice, cash(4001, UUID.randomUUID())));
        var payment = answer(201, pay(admin, invoice, cash(2000, UUID.randomUUID()))).path("id").asString();
        standing(admin, invoice, "partially_paid", 2000, 0, 2900);
        answer(200, call(admin, "POST", "/admin/billing/payments/" + awaited + "/settle", body("status", "paid")));
        answer(409, call(admin, "POST", "/admin/billing/payments/" + awaited + "/settle", body("status", "paid")));
        standing(admin, invoice, "partially_paid", 2900, 0, 2000);
        answer(201, pay(admin, invoice, cash(2000, UUID.randomUUID())));
        standing(admin, invoice, "paid", 4900, 0, 0);
        answer(409, pay(admin, invoice, cash(1, UUID.randomUUID())));
        answer(409, call(admin, "POST", "/admin/billing/invoices/" + invoice + "/cancel", null));

        var refund = answer(201, call(admin, "POST", "/admin/billing/payments/" + payment + "/refund",
                refunding(500, UUID.randomUUID()))).path("id").asString();
        standing(admin, invoice, "paid", 4900, 500, 0);
        answer(422, call(admin, "POST", "/admin/billing/payments/" + payment + "/refund",
                refunding(1501, UUID.randomUUID())));
        // A mistake is marked, not erased: the refund first, then the payment it came from.
        answer(409, call(admin, "POST", "/admin/billing/payments/" + payment + "/cancel", body("reason", "no")));
        answer(200, call(admin, "POST", "/admin/billing/payments/" + refund + "/cancel", body("reason", "wrong")));
        answer(200, call(admin, "POST", "/admin/billing/payments/" + payment + "/cancel", body("reason", "wrong")));
        standing(admin, invoice, "partially_paid", 2900, 0, 2000);
        assertThat(answer(200, call(admin, "GET", "/admin/billing/payments?invoiceId=" + invoice, null))
                .path("total").asInt()).isEqualTo(4);

        // The team sees its money, without the administrators' notes.
        var summary = answer(200, call(owner, "GET", "/teams/" + team + "/billing", null));
        assertThat(summary.path("subscription").path("planName").asString()).isEqualTo("Team");
        assertThat(summary.path("balances").get(0).path("receivedMinor").asLong()).isEqualTo(2900);
        assertThat(answer(200, call(owner, "GET", "/teams/" + team + "/billing/payments", null)).path("items")
                .get(0).path("recordedBy").asString()).isEmpty();
        assertThat(answer(200, call(admin, "GET", "/admin/billing/summary", null)).path("balances").toString())
                .contains("USD");
        if (builtWith("search")) {
            assertThat(answer(200, call(admin, "GET", "/search?q=" + first.path("number").asString(), null))
                    .path("invoices").toString()).contains(invoice);
        }
    }

    @Test
    void recordsOnceAndNeverTakesMoreThanIsOwed() throws Exception {
        var admin = administrator("Racer");
        var team = team(Person.join(this, "Raced"));
        var invoice = billed(admin, team);

        var key = UUID.randomUUID();
        var same = together(6, () -> pay(admin, invoice, cash(900, key)));
        assertThat(same).allMatch(r -> r.statusCode() == 201);
        assertThat(same.stream().map(r -> body(r).path("id").asString()).distinct()).hasSize(1);
        standing(admin, invoice, "partially_paid", 900, 0, 4000);
        answer(409, pay(admin, invoice, cash(901, key)));

        var different = together(6, () -> pay(admin, invoice, cash(4000, UUID.randomUUID())).statusCode());
        assertThat(different.stream().sorted()).containsExactly(201, 409, 409, 409, 409, 409);
        standing(admin, invoice, "paid", 4900, 0, 0);

        var payment = body(same.getFirst()).path("id").asString();
        var refunds = together(6, () -> call(admin, "POST", "/admin/billing/payments/" + payment + "/refund",
                refunding(200, UUID.randomUUID())).statusCode());
        // 900 holds four refunds of 200 and no fifth.
        assertThat(refunds.stream().filter(status -> status == 201)).hasSize(4);
        standing(admin, invoice, "paid", 4900, 800, 0);

        var again = UUID.randomUUID();
        var once = together(4, () -> call(admin, "POST", "/admin/billing/payments/" + payment + "/refund",
                refunding(100, again)));
        assertThat(once.stream().map(r -> body(r).path("id").asString()).distinct()).hasSize(1);
        standing(admin, invoice, "paid", 4900, 900, 0);
    }

    @Test
    void numbersInvoicesInOrderWithoutGaps() throws Exception {
        var admin = administrator("Numberer");
        var team = team(Person.join(this, "Numbered"));
        var drafts = new ArrayList<String>();
        for (var i = 0; i < 6; i++) {
            drafts.add(answer(201, call(admin, "POST", "/admin/billing/invoices", draft(team, 100))).path("id")
                    .asString());
        }
        var next = new java.util.concurrent.atomic.AtomicInteger();
        var issued = together(6, () -> body(call(admin, "POST",
                "/admin/billing/invoices/" + drafts.get(next.getAndIncrement()) + "/issue", null))
                .path("number").asString());
        var numbers = issued.stream().map(number -> Integer.parseInt(number.substring(9))).sorted().toList();
        assertThat(numbers).containsExactly(java.util.stream.IntStream.range(0, 6)
                .mapToObj(i -> numbers.getFirst() + i).toArray(Integer[]::new));
    }

    private String draft(String team, long amount) {
        return body("teamId", team, "currency", "USD", "items",
                List.of(Map.of("description", "Setup", "quantity", 2, "unitAmountMinor", amount)));
    }

    @Test
    void keepsAnIssuedInvoiceAsItIs() {
        var admin = administrator("Keeper");
        var owner = Person.join(this, "Kept");
        var team = team(owner);
        var id = answer(201, call(admin, "POST", "/admin/billing/invoices", draft(team, 100))).path("id").asString();
        var mine = "/teams/" + team + "/billing/invoices/" + id;
        // A team never sees a draft.
        answer(404, call(owner, "GET", mine, null));
        var changed = answer(200, call(admin, "PATCH", "/admin/billing/invoices/" + id, body("currency", "USD",
                "items", List.of(Map.of("description", "Support", "quantity", 3, "unitAmountMinor", 333)),
                "taxLabel", "VAT", "taxRateBps", 750)));
        assertThat(changed.path("subtotalMinor").asLong()).isEqualTo(999);
        assertThat(changed.path("taxMinor").asLong()).isEqualTo(75);
        answer(200, call(admin, "POST", "/admin/billing/invoices/" + id + "/issue", null));
        answer(409, call(admin, "PATCH", "/admin/billing/invoices/" + id, draft(team, 1)));
        answer(409, call(admin, "POST", "/admin/billing/invoices/" + id + "/issue", null));
        var invoice = UUID.fromString(id);
        // The database holds to it, whatever the program does.
        for (var change : List.of("UPDATE invoices SET total_minor = 1, subtotal_minor = 1, tax_minor = 0 WHERE id = ?",
                "DELETE FROM invoices WHERE id = ?", "DELETE FROM invoice_items WHERE invoice_id = ?",
                "UPDATE invoice_items SET description = 'Other' WHERE invoice_id = ?")) {
            assertThatThrownBy(() -> jdbc.update(change, invoice)).as(change).isInstanceOf(DataAccessException.class);
        }
        answer(200, call(admin, "POST", "/admin/billing/invoices/" + id + "/cancel", null));
        answer(409, call(admin, "POST", "/admin/billing/invoices/" + id + "/cancel", null));
        answer(409, pay(admin, id, cash(1, UUID.randomUUID())));
    }

    @Test
    void refusesWhatCannotBeBilled() {
        var admin = administrator("Refuser");
        var team = team(Person.join(this, "Refused"));
        var plan = plan(admin, 4900);
        assertThat(answer(422, call(admin, "POST", "/admin/billing/plans", body("code", "Not A Code", "name", "",
                "priceMinor", -1, "currency", "XXX", "interval", "week", "active", true))).path("error")
                .path("fields").propertyNames()).contains("code", "name", "priceMinor", "currency", "interval");
        answer(422, call(admin, "POST", "/admin/billing/subscriptions", body("teamId", UUID.randomUUID(), "planId",
                plan)));
        answer(422, call(admin, "POST", "/admin/billing/subscriptions", body("teamId", team, "planId", plan,
                "startsOn", LocalDate.now(ZoneOffset.UTC).minusDays(32).toString())));
        answer(201, call(admin, "POST", "/admin/billing/subscriptions", body("teamId", team, "planId", plan)));
        answer(409, call(admin, "POST", "/admin/billing/subscriptions", body("teamId", team, "planId", plan)));
        var lines = answer(422, call(admin, "POST", "/admin/billing/invoices", body("teamId", team, "currency",
                "USD", "items", List.of(Map.of("description", "", "quantity", 0, "unitAmountMinor", -1)))));
        assertThat(lines.path("error").path("fields").propertyNames()).contains("items.0.description",
                "items.0.quantity", "items.0.unitAmountMinor");
        answer(422, call(admin, "POST", "/admin/billing/invoices", body("teamId", team, "currency", "USD", "items",
                List.of(Map.of("description", "All", "quantity", 100000, "unitAmountMinor", 1_000_000_000_000L)))));
        var nothing = answer(201, call(admin, "POST", "/admin/billing/invoices", draft(team, 0))).path("id")
                .asString();
        answer(409, call(admin, "POST", "/admin/billing/invoices/" + nothing + "/issue", null));
        answer(422, call(admin, "GET", "/admin/billing/invoices?status=unknown", null));
    }

    @Test
    void billsWhatTimeBringsOnceHoweverOftenItRuns() throws Exception {
        var admin = administrator("Clockwork");
        var owner = Person.join(this, "Patient");
        var team = team(owner);
        var invoice = billed(admin, team);
        // As if the plan had begun two months and a few days ago.
        var start = LocalDate.now(ZoneOffset.UTC).minusMonths(2).minusDays(3);
        jdbc.update("UPDATE subscriptions SET started_on = ?, period_start = ?, period_end = ? "
                + "WHERE team_id = CAST(? AS uuid)", start, start, start.plusMonths(1), team);
        together(4, () -> {
            run.run();
            return true;
        });
        // The first, and one for each of the two periods that have begun since.
        assertThat(invoicesOf(admin, team).size()).isEqualTo(3);
        run.run();
        assertThat(invoicesOf(admin, team).size()).isEqualTo(3);

        // Past its day, an unpaid invoice is told of, once.
        var second = invoicesOf(admin, team).get(1).path("id").asString();
        assertThat(second).isNotEqualTo(invoice);
        var drafted = answer(201, call(admin, "POST", "/admin/billing/invoices", draft(team, 100))).path("id")
                .asString();
        jdbc.update("UPDATE invoices SET due_on = current_date - 1 WHERE id = CAST(? AS uuid)", drafted);
        answer(200, call(admin, "POST", "/admin/billing/invoices/" + drafted + "/issue", null));
        // A due day that has passed by the time of issue is moved on, so this one is not overdue.
        assertThat(answer(200, call(admin, "GET", "/admin/billing/invoices/" + drafted, null)).path("overdue")
                .asBoolean()).isFalse();
        var told = "SELECT count(*) FROM notifications WHERE user_id = ? AND event_type = 'billing.invoice_overdue'";
        assertThat(jdbc.queryForObject(told, Integer.class, owner.id())).isZero();
    }

    @Test
    void endsAPlanWithItsTeam() {
        var admin = administrator("Closer");
        var owner = Person.join(this, "Closing");
        var team = team(owner);
        billed(admin, team);
        answer(200, call(owner, "POST", "/teams/" + team + "/archive", null));
        var ended = answer(200, call(admin, "GET", "/admin/billing/subscriptions?teamId=" + team, null))
                .path("items").get(0);
        assertThat(ended.path("status").asString()).isEqualTo("cancelled");
        answer(422, call(admin, "POST", "/admin/billing/subscriptions",
                body("teamId", team, "planId", plan(admin, 100))));
        // Its invoices stay.
        assertThat(invoicesOf(admin, team).size()).isEqualTo(1);

        var other = team(owner);
        billed(admin, other);
        answer(204, call(owner, "DELETE", "/teams/" + other, body("currentPassword", Person.PASSWORD)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM subscriptions WHERE team_id = CAST(? AS uuid) "
                + "AND status = 'active'", Integer.class, other)).isZero();
    }

    @Test
    void showsAndChangesBillingOnlyForThoseWhoMay() throws Exception {
        var admin = administrator("Guard");
        var owner = Person.join(this, "Mine");
        var stranger = Person.join(this, "Stranger");
        var team = team(owner);
        var invoice = billed(admin, team);
        var theirs = billed(admin, team(stranger));
        var at = "/teams/" + team + "/billing";
        for (var path : List.of("", "/invoices", "/invoices/" + invoice, "/invoices/" + invoice + "/pdf",
                "/payments")) {
            answer(404, call(stranger, "GET", at + path, null));
        }
        // Another team's invoice is not found under one's own.
        answer(404, call(owner, "GET", at + "/invoices/" + theirs, null));
        for (var path : List.of("/summary", "/teams", "/plans", "/subscriptions", "/invoices", "/payments",
                "/settings")) {
            answer(403, call(owner, "GET", "/admin/billing" + path, null));
        }
        answer(403, pay(owner, invoice, cash(1, UUID.randomUUID())));
        assertThat(answer(200, call(owner, "GET", "/billing/plans", null)).path("items").get(0).path("subscribers")
                .asInt()).isZero();

        if (builtWith("integrations")) {
            // A key that may read invoices reads them, and nothing else of billing.
            var key = answer(201, call(owner, "POST", "/teams/" + team + "/api-keys", body("name", "Books",
                    "permissions", List.of("team:billing.invoice.read"), "expiresInDays", 1, "currentPassword",
                    Person.PASSWORD))).path("secret").asString();
            var bearer = new String[] {"Authorization", "Bearer " + key};
            assertThat(send("GET", "/api/v1" + at + "/invoices", null, bearer).statusCode()).isEqualTo(200);
            assertThat(send("GET", "/api/v1" + at + "/payments", null, bearer).statusCode()).isEqualTo(403);
            assertThat(send("GET", "/api/v1/billing/plans", null, bearer).statusCode()).isEqualTo(403);
        }

        try {
            answer(200, call(admin, "PATCH", "/admin/features/billing", body("enabled", false)));
            answer(403, call(owner, "GET", at, null));
            answer(403, call(admin, "GET", "/admin/billing/invoices", null));
            run.run(); // and does nothing
        } finally {
            answer(200, call(admin, "PATCH", "/admin/features/billing", body("enabled", true)));
        }
    }

    @Test
    void writesInvoicesAsDocumentsInTheReadersLanguage() throws Exception {
        var admin = administrator("Printer");
        var owner = Person.join(this, "Reader");
        var team = team(owner);
        var id = answer(201, call(admin, "POST", "/admin/billing/invoices", body("teamId", team, "currency", "INR",
                "items", List.of(Map.of("description", "Pro \u092f\u094b\u091c\u0928\u093e \u674e " + "long ".repeat(30),
                        "quantity", 1, "unitAmountMinor", 100000)),
                "notes", "\u0915\u0943\u092a\u092f\u093e \u0927\u0928\u094d\u092f\u0935\u093e\u0926\u0964 ".repeat(40))))
                .path("id").asString();
        var draftFile = call(admin, "GET", "/admin/billing/invoices/" + id + "/pdf", null);
        assertThat(draftFile.headers().firstValue("Content-Disposition").orElse("")).contains("draft-invoice.pdf");
        var number = answer(200, call(admin, "POST", "/admin/billing/invoices/" + id + "/issue", null))
                .path("number").asString();
        var file = call(owner, "GET", "/teams/" + team + "/billing/invoices/" + id + "/pdf", null);
        assertThat(file.statusCode()).isEqualTo(200);
        assertThat(file.headers().firstValue("Content-Type").orElse("")).isEqualTo("application/pdf");
        assertThat(file.headers().firstValue("Content-Disposition").orElse("")).contains("attachment")
                .contains(number + ".pdf");
        assertThat(file.body()).startsWith("%PDF-");

        var detail = reads.invoice(UUID.fromString(id), false);
        var english = documents.of(detail, "en").bytes();
        var hindi = documents.of(detail, "hi").bytes();
        assertThat(hindi).isNotEqualTo(english);
        assertThat(new String(english, StandardCharsets.ISO_8859_1)).contains(titled("Invoice " + number));
        assertThat(new String(hindi, StandardCharsets.ISO_8859_1))
                .contains(titled("\u0907\u0928\u0935\u0949\u0907\u0938 " + number));
        // A language nobody offers is answered in the platform's.
        assertThat(documents.of(detail, "tlh").bytes()).isEqualTo(english);
        var keep = System.getProperty("invoice.pdf");
        if (keep != null) {
            java.nio.file.Files.write(java.nio.file.Path.of(keep), hindi);
        }
    }

    private static String titled(String words) {
        var out = new String(("\uFEFF" + words).getBytes(StandardCharsets.UTF_16BE), StandardCharsets.ISO_8859_1);
        return out.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)").replace("\r", "\\r");
    }
}
