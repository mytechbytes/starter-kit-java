package com.mytechbytes.starterkit.billing.controller;

import com.mytechbytes.starterkit.billing.BillingModule;
import com.mytechbytes.starterkit.billing.service.TaxRules;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.service.BillingReads;
import com.mytechbytes.starterkit.billing.service.Money;
import com.mytechbytes.starterkit.common.access.SignedIn;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What anyone signed in may know of billing. */
@RestController
@RequestMapping("/api/v1/billing")
class BillingController {

    private final BillingReads reads;
    private final FeatureFlags features;

    BillingController(BillingReads reads, FeatureFlags features) {
        this.features = features;
        this.reads = reads;
    }

    /** Nothing of billing is answered while it is switched off. */
    @ModelAttribute
    void whileOn() {
        features.require(BillingModule.FLAG);
    }

    @SignedIn
    @GetMapping("/currencies")
    BillingViews.Currencies currencies() {
        return new BillingViews.Currencies(Money.CURRENCIES);
    }

    @SignedIn
    @GetMapping("/states")
    BillingViews.States states() {
        return new BillingViews.States(TaxRules.STATES);
    }

    @SignedIn
    @GetMapping("/plans")
    BillingViews.Plans plans() {
        return new BillingViews.Plans(reads.offered());
    }
}
