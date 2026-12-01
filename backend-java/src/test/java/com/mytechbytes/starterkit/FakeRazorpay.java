package com.mytechbytes.starterkit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for Razorpay: its interface as the server calls it, and what its news is signed with. */
final class FakeRazorpay {

    static final String KEY = "rzp_test_stand_in";
    static final String SECRET = "stand-in-secret";
    static final String HOOK = "stand-in-hook-secret";

    private static FakeRazorpay shared;

    /** A payment page, and what has been paid on it. */
    static final class Link {
        String id;
        long amount;
        String currency;
        String reference;
        String status = "created";
        final List<Map<String, Object>> payments = new CopyOnWriteArrayList<>();
    }

    final Map<String, Link> links = new ConcurrentHashMap<>();
    final List<Map<String, Object>> refunds = new CopyOnWriteArrayList<>();
    final Map<String, List<Map<String, Object>>> orders = new ConcurrentHashMap<>();
    final Map<String, String> mandates = new ConcurrentHashMap<>();
    final List<String> forgotten = new CopyOnWriteArrayList<>();
    final AtomicInteger charges = new AtomicInteger();

    /** What the next refunds come to: "processed", "pending" or "failed". */
    volatile String refunding = "processed";
    /** What a charge of a saved card comes to: "captured" or "failed". */
    volatile String charging = "captured";
    /** Whether the provider answers at all. */
    volatile boolean away;

    private final AtomicInteger numbers = new AtomicInteger();
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpServer server;

    private FakeRazorpay() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::answer);
        server.start();
    }

    static synchronized FakeRazorpay shared() {
        if (shared == null) {
            shared = new FakeRazorpay();
        }
        return shared;
    }

    String address() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private String next(String kind) {
        // Names no other run of the tests has used, as the database may have seen those.
        return kind + "_" + System.nanoTime() + "_" + numbers.incrementAndGet();
    }

    static String sign(String body) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(HOOK.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The payer pays a page. */
    String pay(String linkId, long amount) {
        var link = links.get(linkId);
        var payment = next("pay");
        link.status = "paid";
        link.payments.add(Map.of("payment_id", payment, "amount", amount, "status", "captured"));
        return payment;
    }

    List<Map<String, Object>> refundsOf(String payment) {
        return refunds.stream().filter(r -> r.get("payment_id").equals(payment)).toList();
    }

    private static Map<String, Object> object(Object... pairs) {
        var out = new LinkedHashMap<String, Object>();
        for (var i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], pairs[i + 1]);
        }
        return out;
    }

    private void send(HttpExchange exchange, int status, Object value) throws IOException {
        var bytes = json.writeValueAsBytes(value);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private Object refused(String why) {
        return object("error", object("code", "BAD_REQUEST_ERROR", "description", why));
    }

    @SuppressWarnings("unchecked")
    private void answer(HttpExchange exchange) throws IOException {
        var wanted = "Basic " + Base64.getEncoder()
                .encodeToString((KEY + ":" + SECRET).getBytes(StandardCharsets.UTF_8));
        if (!wanted.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
            send(exchange, 401, refused("who are you"));
            return;
        }
        if (away) {
            send(exchange, 503, refused("away"));
            return;
        }
        var method = exchange.getRequestMethod();
        var path = exchange.getRequestURI().getPath().substring("/v1/".length()).split("/");
        var sent = exchange.getRequestBody().readAllBytes();
        Map<String, Object> in = sent.length == 0 ? Map.of() : json.readValue(sent, Map.class);
        switch (path[0]) {
            case "payment_links" -> {
                if (path.length == 1) {
                    var link = new Link();
                    link.id = next("plink");
                    link.amount = ((Number) in.get("amount")).longValue();
                    link.currency = (String) in.get("currency");
                    link.reference = (String) in.get("reference_id");
                    links.put(link.id, link);
                    send(exchange, 200, object("id", link.id, "short_url", address() + "/pay/" + link.id));
                    return;
                }
                var link = links.get(path[1]);
                if (path.length == 3) {
                    if (!link.status.equals("created")) {
                        send(exchange, 400, refused("the link is " + link.status));
                        return;
                    }
                    link.status = "cancelled";
                }
                send(exchange, 200, object("id", link.id, "status", link.status, "currency", link.currency,
                        "payments", link.payments));
            }
            case "payments" -> {
                if (path[1].equals("create")) {
                    var payment = next("pay");
                    charges.incrementAndGet();
                    orders.get((String) in.get("order_id")).add(object("id", payment, "amount", in.get("amount"),
                            "currency", in.get("currency"), "status", charging, "error_description",
                            charging.equals("failed") ? "declined" : ""));
                    send(exchange, 200, object("razorpay_payment_id", payment));
                } else if (path.length == 2) {
                    send(exchange, 200, object("id", path[1], "token_id", "token_" + path[1]));
                } else if (method.equals("GET")) {
                    send(exchange, 200, object("items", refundsOf(path[1])));
                } else {
                    var refund = object("id", next("rfnd"), "payment_id", path[1], "receipt", in.get("receipt"),
                            "amount", in.get("amount"), "currency", "INR", "status", refunding);
                    refunds.add(refund);
                    send(exchange, 200, refund);
                }
            }
            case "subscription_registration" -> {
                var id = next("inv");
                mandates.put(id, "");
                send(exchange, 200, object("id", id, "customer_id", next("cust"), "short_url",
                        address() + "/card/" + id));
            }
            case "invoices" -> {
                var paid = mandates.getOrDefault(path[1], "");
                send(exchange, 200, object("status", paid.isEmpty() ? "issued" : "paid", "payment_id", paid));
            }
            case "customers" -> {
                if (method.equals("DELETE")) {
                    forgotten.add(path[3]);
                    send(exchange, 200, object("deleted", true));
                } else {
                    send(exchange, 200, object("card", object("network", "Visa", "last4", "1111"),
                            "recurring_details", object("status", "confirmed")));
                }
            }
            case "orders" -> {
                if (path.length == 1) {
                    var id = next("order");
                    orders.put(id, new CopyOnWriteArrayList<>(new ArrayList<>()));
                    send(exchange, 200, object("id", id));
                } else {
                    send(exchange, 200, object("items", orders.get(path[1])));
                }
            }
            default -> send(exchange, 404, refused("nothing here"));
        }
    }

    /** The person saves their card on the provider's page. */
    String saveCard(String mandate) {
        var payment = next("pay");
        mandates.put(mandate, payment);
        return payment;
    }
}
