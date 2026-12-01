package com.mytechbytes.starterkit.billing.gateway;

import java.time.Instant;
import java.util.List;

/** A provider that can also save a card, with the bank's agreement, and charge it later. */
public interface RecurringGateway extends PaymentGateway {

    record MandateRequest(String reference, String name, String email, String contact, String description,
            long proofMinor, long maxMinor, String currency, Instant expiresAt) {
    }

    record Mandate(String id, String customerId, String url) {
    }

    record MandateState(LinkStatus status, String paymentId) {
    }

    /** Whether a saved card may be charged: the bank has not said, it may, or it was refused or stopped. */
    enum CardStatus { AWAITED, READY, REFUSED }

    record Card(CardStatus status, String label) {
    }

    record ChargeRequest(String reference, long amountMinor, String currency, String customerId, String cardId,
            String name, String email, String contact, String description) {
    }

    record OrderPayment(Money money, boolean captured, boolean failed, String reason) {
    }

    boolean chargesIn(String currency);

    Mandate createMandate(MandateRequest request);

    MandateState mandate(String id);

    /** The card saved by a payment, or empty while there is none. */
    String paymentCard(String paymentId);

    Card card(String customerId, String cardId);

    void forgetCard(String customerId, String cardId);

    String createOrder(ChargeRequest request);

    /** Charges the saved card for an order, and names the payment. */
    String charge(String orderId, ChargeRequest request);

    List<OrderPayment> orderPayments(String orderId);
}
