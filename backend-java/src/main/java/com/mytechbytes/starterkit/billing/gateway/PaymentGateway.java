package com.mytechbytes.starterkit.billing.gateway;

import java.time.Instant;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * A service that takes money online on the payer's own pages: the application never sees a card. Each provider is one
 * strategy of this interface. Every call may fail with an {@link Unreachable} fault, after which what happened is not
 * known and has to be asked; a {@link Rejected} one means the provider refused, and nothing happened.
 */
public interface PaymentGateway {

    record LinkRequest(String reference, long amountMinor, String currency, String description, String name,
            String email, String returnUrl, Instant expiresAt) {
    }

    record Link(String id, String url) {
    }

    enum LinkStatus { OPEN, PAID, EXPIRED, CANCELLED }

    /** Money the provider says it has received. */
    record Money(String id, long amountMinor, String currency) {
    }

    record LinkState(LinkStatus status, List<Money> payments) {
    }

    enum RefundStatus { PENDING, PROCESSED, FAILED }

    /** {@code reference} is ours, given when the refund was asked for. */
    record Refund(String id, String paymentId, String reference, long amountMinor, String currency,
            RefundStatus status) {
    }

    enum EventKind {
        LINK_PAID, LINK_EXPIRED, LINK_CANCELLED, REFUND_CHANGED, MANDATE_CHANGED, CHARGE_CHANGED, OTHER
    }

    /** News from the provider. Only what its kind speaks of is filled in. */
    record Event(EventKind kind, String linkId, String reference, Money payment, Refund refund, String mandateId,
            String cardId, String orderId) {
    }

    /** The provider refused: asking the same again will not help, and nothing was done. */
    final class Rejected extends RuntimeException {
        public Rejected(String reason) {
            super("the payment provider refused: " + reason);
        }
    }

    /** The provider could not be asked, or did not say what happened. */
    final class Unreachable extends RuntimeException {
        public Unreachable(String why, Throwable cause) {
            super(why, cause);
        }

        public Unreachable(String why) {
            super(why);
        }
    }

    /** News whose signature does not hold: not from the provider, or changed on the way. */
    final class BadSignature extends RuntimeException {
        public BadSignature() {
            super("the callback's signature does not hold");
        }
    }

    /** The name kept with each record, and in the address news is posted to. */
    String name();

    /** Whether an amount of a currency can be asked for at all. */
    boolean payable(long amountMinor, String currency);

    Link createLink(LinkRequest request);

    LinkState link(String id);

    void cancelLink(String id);

    List<Refund> refunds(String paymentId);

    /** Asks for money back. Asked again with the same reference, it is given back once. */
    Refund refund(String paymentId, long amountMinor, String reference);

    /** Reads news posted by the provider, once its signature is shown to hold. */
    Event callback(UnaryOperator<String> header, byte[] body);
}
