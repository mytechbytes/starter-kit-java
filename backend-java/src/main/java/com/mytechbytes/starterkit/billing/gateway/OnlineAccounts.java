package com.mytechbytes.starterkit.billing.gateway;

import java.util.Optional;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** The account money is taken through online, where one is set up. */
@Component
public class OnlineAccounts {

    private final PaymentGateway gateway;
    private final boolean recurring;

    OnlineAccounts(Settings settings, JsonMapper json) {
        var account = settings.razorpay();
        this.gateway = account == null ? null : new RazorpayGateway(account, json);
        this.recurring = account != null && account.recurring();
    }

    public Optional<PaymentGateway> gateway() {
        return Optional.ofNullable(gateway);
    }

    /** The provider that charges saved cards: only where the account is said to be able to. */
    public Optional<RecurringGateway> recurring() {
        return recurring && gateway instanceof RecurringGateway able ? Optional.of(able) : Optional.empty();
    }
}
