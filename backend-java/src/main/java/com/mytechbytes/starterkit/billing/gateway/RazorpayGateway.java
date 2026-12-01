package com.mytechbytes.starterkit.billing.gateway;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.mytechbytes.starterkit.config.Settings;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Razorpay, over its own interface: payment pages, refunds, saved cards and signed news. */
class RazorpayGateway implements RecurringGateway {

    static final String SIGNATURE_HEADER = "X-Razorpay-Signature";
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final int MOST_ANSWER = 1 << 20;
    private static final Set<String> THOUSANDTHS = Set.of("BHD", "KWD", "OMR");

    private final Settings.Razorpay account;
    private final JsonMapper json;
    // Redirects are never followed: the account's key goes only where it was sent.
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER).build();

    RazorpayGateway(Settings.Razorpay account, JsonMapper json) {
        this.account = account;
        this.json = json;
    }

    @Override
    public String name() {
        return "razorpay";
    }

    @Override
    public boolean payable(long amountMinor, String currency) {
        if (amountMinor <= 0) {
            return false;
        }
        if (currency.equals("INR")) {
            return amountMinor >= 100;
        }
        return !THOUSANDTHS.contains(currency) || amountMinor % 10 == 0;
    }

    private static Map<String, Object> object(Object... pairs) {
        var out = new LinkedHashMap<String, Object>();
        for (var i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], pairs[i + 1]);
        }
        return out;
    }

    private static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private JsonNode call(String method, String path, Object body, String... headers) {
        var request = HttpRequest.newBuilder(URI.create(account.apiUrl() + path)).timeout(TIMEOUT)
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                        (account.keyId() + ":" + account.keySecret()).getBytes(StandardCharsets.UTF_8)));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        for (var i = 0; i < headers.length; i += 2) {
            request.header(headers[i], headers[i + 1]);
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        int status;
        byte[] answer;
        try {
            var response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            status = response.statusCode();
            try (var in = response.body()) {
                answer = in.readNBytes(MOST_ANSWER);
            }
        } catch (IOException e) {
            throw new Unreachable("razorpay could not be reached", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unreachable("the call to razorpay was interrupted", e);
        }
        JsonNode read = null;
        try {
            read = answer.length == 0 ? null : json.readTree(answer);
        } catch (JacksonException e) {
            if (status / 100 == 2) {
                throw new Unreachable("razorpay sent what cannot be read", e);
            }
        }
        if (status / 100 != 2) {
            var reason = read == null ? "" : text(read.path("error"), "description");
            if (reason.isEmpty()) {
                reason = "answered " + status;
            }
            if (status == 400) {
                throw new Rejected(reason);
            }
            throw new Unreachable("razorpay answered " + status + ": " + reason);
        }
        return read == null ? json.createObjectNode() : read;
    }

    private static String text(JsonNode node, String name) {
        var value = node.path(name);
        return value.isString() ? value.asString() : "";
    }

    private static String page(String address) {
        if (address.startsWith("https://") || address.startsWith("http://")) {
            return address;
        }
        throw new Unreachable("razorpay made a link without an address");
    }

    private static String named(String id, String what) {
        if (id.isEmpty()) {
            throw new Unreachable("razorpay answered " + what + " without naming it");
        }
        return id;
    }

    @Override
    public Link createLink(LinkRequest in) {
        var customer = new LinkedHashMap<String, Object>();
        if (!in.name().isEmpty()) {
            customer.put("name", in.name());
        }
        if (!in.email().isEmpty()) {
            customer.put("email", in.email());
        }
        var out = call("POST", "/v1/payment_links", object("amount", in.amountMinor(), "currency", in.currency(),
                "accept_partial", false, "reference_id", in.reference(), "description", in.description(), "customer",
                customer, "notify", object("sms", false, "email", false), "reminder_enable", false, "expire_by",
                in.expiresAt().getEpochSecond(), "callback_url", in.returnUrl(), "callback_method", "get"));
        return new Link(named(text(out, "id"), "a link"), page(text(out, "short_url")));
    }

    @Override
    public LinkState link(String id) {
        var out = call("GET", "/v1/payment_links/" + segment(id), null);
        var status = switch (text(out, "status")) {
            case "paid" -> LinkStatus.PAID;
            case "expired" -> LinkStatus.EXPIRED;
            case "cancelled" -> LinkStatus.CANCELLED;
            default -> LinkStatus.OPEN;
        };
        var payments = new ArrayList<Money>();
        for (var p : out.path("payments")) {
            if (text(p, "status").equals("captured")) {
                payments.add(new Money(text(p, "payment_id"), p.path("amount").asLong(), text(out, "currency")));
            }
        }
        return new LinkState(status, payments);
    }

    @Override
    public void cancelLink(String id) {
        call("POST", "/v1/payment_links/" + segment(id) + "/cancel", null);
    }

    private static Refund refundOf(JsonNode e) {
        var status = switch (text(e, "status")) {
            case "processed" -> RefundStatus.PROCESSED;
            case "failed" -> RefundStatus.FAILED;
            default -> RefundStatus.PENDING;
        };
        return new Refund(text(e, "id"), text(e, "payment_id"), text(e, "receipt"), e.path("amount").asLong(),
                text(e, "currency"), status);
    }

    @Override
    public List<Refund> refunds(String paymentId) {
        var out = new ArrayList<Refund>();
        call("GET", "/v1/payments/" + segment(paymentId) + "/refunds?count=100", null).path("items")
                .forEach(item -> out.add(refundOf(item)));
        return out;
    }

    @Override
    public Refund refund(String paymentId, long amountMinor, String reference) {
        var out = call("POST", "/v1/payments/" + segment(paymentId) + "/refund",
                object("amount", amountMinor, "speed", "normal", "receipt", reference), "X-Refund-Idempotency",
                reference);
        named(text(out, "id"), "a refund");
        return refundOf(out);
    }

    static String sign(String secret, byte[] body) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public Event callback(UnaryOperator<String> header, byte[] body) {
        var given = header.apply(SIGNATURE_HEADER);
        var wanted = sign(account.webhookSecret(), body).getBytes(StandardCharsets.US_ASCII);
        if (given == null || !MessageDigest.isEqual(wanted,
                given.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII))) {
            throw new BadSignature();
        }
        var in = json.readTree(body);
        var payload = in.path("payload");
        var link = payload.path("payment_link").path("entity");
        var payment = payload.path("payment").path("entity");
        var kind = EventKind.OTHER;
        Money money = null;
        Refund refund = null;
        var mandate = "";
        var card = "";
        var order = "";
        var event = text(in, "event");
        switch (event) {
            case "payment_link.paid" -> {
                if (!text(link, "id").isEmpty() && !text(payment, "id").isEmpty()
                        && text(payment, "status").equals("captured")) {
                    kind = EventKind.LINK_PAID;
                    money = new Money(text(payment, "id"), payment.path("amount").asLong(), text(payment, "currency"));
                }
            }
            case "payment_link.expired" -> kind = EventKind.LINK_EXPIRED;
            case "payment_link.cancelled" -> kind = EventKind.LINK_CANCELLED;
            case "token.confirmed", "token.rejected", "token.paused", "token.cancelled" -> {
                card = text(payload.path("token").path("entity"), "id");
                kind = card.isEmpty() ? kind : EventKind.MANDATE_CHANGED;
            }
            case "invoice.paid", "invoice.expired" -> {
                mandate = text(payload.path("invoice").path("entity"), "id");
                kind = mandate.isEmpty() ? kind : EventKind.MANDATE_CHANGED;
            }
            case "payment.captured", "payment.failed", "order.paid" -> {
                order = text(payment, "order_id");
                if (order.isEmpty()) {
                    order = text(payload.path("order").path("entity"), "id");
                }
                kind = order.isEmpty() ? kind : EventKind.CHARGE_CHANGED;
            }
            case "refund.created", "refund.processed", "refund.failed" -> {
                var found = refundOf(payload.path("refund").path("entity"));
                if (!found.id().isEmpty() && !found.paymentId().isEmpty()) {
                    kind = EventKind.REFUND_CHANGED;
                    refund = event.equals("refund.failed") ? new Refund(found.id(), found.paymentId(),
                            found.reference(), found.amountMinor(), found.currency(), RefundStatus.FAILED) : found;
                }
            }
            default -> { }
        }
        return new Event(kind, text(link, "id"), text(link, "reference_id"), money, refund, mandate, card, order);
    }

    // --- Saved cards.

    @Override
    public boolean chargesIn(String currency) {
        return currency.equals("INR");
    }

    @Override
    public Mandate createMandate(MandateRequest in) {
        var out = call("POST", "/v1/subscription_registration/auth_links", object(
                "customer", object("name", in.name(), "email", in.email(), "contact", in.contact()), "type", "link",
                "amount", in.proofMinor(), "currency", in.currency(), "description", in.description(),
                "subscription_registration",
                object("method", "card", "max_amount", in.maxMinor(), "frequency", "as_presented"), "receipt",
                in.reference(), "email_notify", false, "sms_notify", false, "expire_by",
                in.expiresAt().getEpochSecond()));
        return new Mandate(named(text(out, "id"), "a registration link"),
                named(text(out, "customer_id"), "a customer"), page(text(out, "short_url")));
    }

    @Override
    public MandateState mandate(String id) {
        var out = call("GET", "/v1/invoices/" + segment(id), null);
        var status = switch (text(out, "status")) {
            case "paid" -> LinkStatus.PAID;
            case "expired" -> LinkStatus.EXPIRED;
            case "cancelled", "deleted" -> LinkStatus.CANCELLED;
            default -> LinkStatus.OPEN;
        };
        return new MandateState(status, text(out, "payment_id"));
    }

    @Override
    public String paymentCard(String paymentId) {
        return text(call("GET", "/v1/payments/" + segment(paymentId), null), "token_id");
    }

    private static String cardPath(String customerId, String cardId) {
        return "/v1/customers/" + segment(customerId) + "/tokens/" + segment(cardId);
    }

    @Override
    public Card card(String customerId, String cardId) {
        var out = call("GET", cardPath(customerId, cardId), null);
        var status = switch (text(out.path("recurring_details"), "status")) {
            case "confirmed" -> CardStatus.READY;
            case "rejected", "cancelled", "paused" -> CardStatus.REFUSED;
            default -> CardStatus.AWAITED;
        };
        var last = text(out.path("card"), "last4");
        var label = last.matches("[0-9]{4}")
                ? (text(out.path("card"), "network") + " •••• " + last).strip() : "";
        return new Card(status, label);
    }

    @Override
    public void forgetCard(String customerId, String cardId) {
        call("DELETE", cardPath(customerId, cardId), null);
    }

    @Override
    public String createOrder(ChargeRequest in) {
        return named(text(call("POST", "/v1/orders", object("amount", in.amountMinor(), "currency", in.currency(),
                "payment_capture", true, "receipt", in.reference())), "id"), "an order");
    }

    @Override
    public String charge(String orderId, ChargeRequest in) {
        return named(text(call("POST", "/v1/payments/create/recurring", object("email", in.email(), "contact",
                in.contact(), "amount", in.amountMinor(), "currency", in.currency(), "order_id", orderId,
                "customer_id", in.customerId(), "token", in.cardId(), "recurring", true, "description",
                in.description())), "razorpay_payment_id"), "a charge");
    }

    @Override
    public List<OrderPayment> orderPayments(String orderId) {
        var out = new ArrayList<OrderPayment>();
        for (var p : call("GET", "/v1/orders/" + segment(orderId) + "/payments", null).path("items")) {
            var status = text(p, "status");
            out.add(new OrderPayment(new Money(text(p, "id"), p.path("amount").asLong(), text(p, "currency")),
                    status.equals("captured") || status.equals("refunded"), status.equals("failed"),
                    text(p, "error_description")));
        }
        return out;
    }
}
