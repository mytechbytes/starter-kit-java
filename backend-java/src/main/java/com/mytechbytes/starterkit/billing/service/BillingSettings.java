package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import tools.jackson.core.type.TypeReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.dto.Party;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** How invoices are made: their currency, how long there is to pay, the tax, and who they are from. */
@Service
@Transactional
public class BillingSettings {

    private static final String CURRENCY = "billing_currency";
    private static final String DUE_DAYS = "billing_due_days";
    private static final String TAX = "billing_tax";
    private static final String SELLER = "billing_seller";

    private final PlatformSettings platform;
    private final Permissions permissions;
    private final BillingRecords records;
    private final JsonMapper json;

    BillingSettings(PlatformSettings platform, Permissions permissions, BillingRecords records, JsonMapper json) {
        this.platform = platform;
        this.permissions = permissions;
        this.records = records;
        this.json = json;
    }

    private <T> T read(String key, Class<T> type) {
        return json.readValue(platform.raw(key), type);
    }

    @Transactional(readOnly = true)
    public BillingInputs.Settings get() {
        var tax = read(TAX, BillingInputs.TaxRule.class);
        var mode = TaxRules.GST.equals(tax.mode()) ? TaxRules.GST : TaxRules.SINGLE;
        return new BillingInputs.Settings(read(CURRENCY, String.class), read(DUE_DAYS, Integer.class),
                new BillingInputs.TaxRule(Checks.trimmed(tax.label()), tax.rateBps(), mode,
                        Checks.trimmed(tax.sac()), Checks.trimmed(tax.exportNote())),
                read(SELLER, Party.class),
                json.readValue(platform.raw(BillingLimits.FREE),
                        new TypeReference<LinkedHashMap<String, Integer>>() { }));
    }

    public BillingInputs.Settings save(UUID by, BillingInputs.Settings in) {
        permissions.require(by, "platform:settings.settings.update");
        var problems = new LinkedHashMap<String, Text>();
        if (Money.currency(in.currency()).isEmpty()) {
            problems.put("currency", Text.of(BillingMessage.CHOOSE_CURRENCY));
        }
        if (in.dueDays() < 0 || in.dueDays() > 365) {
            problems.put("dueDays", Text.of(BillingMessage.BILL_DAYS));
        }
        var tax = in.tax() == null ? new BillingInputs.TaxRule("", 0, "", "", "") : in.tax();
        var label = Checks.trimmed(tax.label());
        if (Checks.longerThan(label, 30)) {
            problems.put("tax.label", atMost(30));
        }
        if (tax.rateBps() < 0 || tax.rateBps() > 10_000) {
            problems.put("tax.rateBps", Text.of(BillingMessage.TAX_RATE));
        }
        var mode = Checks.trimmed(tax.mode()).isEmpty() ? TaxRules.SINGLE : tax.mode().strip();
        if (!mode.equals(TaxRules.SINGLE) && !mode.equals(TaxRules.GST)) {
            problems.put("tax.mode", Text.of(BillingMessage.CHOOSE_TAX_MODE));
        }
        var sac = Checks.trimmed(tax.sac());
        if (!sac.isEmpty() && !sac.matches("[0-9]{4,8}")) {
            problems.put("tax.sac", Text.of(BillingMessage.SAC_FORM));
        }
        var exportNote = Checks.trimmed(tax.exportNote());
        if (Checks.longerThan(exportNote, 300)) {
            problems.put("tax.exportNote", atMost(300));
        }
        var seller = in.seller() == null ? Party.NOBODY : in.seller();
        // With GST the seller is registered in one of India's states; otherwise neither is kept.
        var gst = mode.equals(TaxRules.GST);
        var state = gst ? Checks.trimmed(seller.state()) : "";
        if (gst && TaxRules.state(state).isEmpty()) {
            problems.put("seller.state", Text.of(BillingMessage.GSTIN_SELLER_STATE));
        }
        var name = Checks.trimmed(seller.name());
        var address = Checks.trimmed(seller.address());
        var taxId = Checks.trimmed(seller.taxId());
        if (Checks.longerThan(name, 100)) {
            problems.put("seller.name", atMost(100));
        }
        if (Checks.longerThan(address, 300)) {
            problems.put("seller.address", atMost(300));
        }
        if (Checks.longerThan(taxId, 50)) {
            problems.put("seller.taxId", atMost(50));
        }
        var limits = in.freeLimits() == null ? Map.<String, Integer>of() : in.freeLimits();
        BillingLimits.check(limits, "freeLimits", problems);
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        var country = gst ? TaxRules.INDIA : "";
        var saved = new BillingInputs.Settings(in.currency(), in.dueDays(),
                new BillingInputs.TaxRule(label, tax.rateBps(), mode, sac, exportNote),
                new Party(name, "", "", address, taxId, country, state), limits);
        platform.put(CURRENCY, json.writeValueAsString(saved.currency()), by);
        platform.put(DUE_DAYS, json.writeValueAsString(saved.dueDays()), by);
        platform.put(TAX, json.writeValueAsString(saved.tax()), by);
        platform.put(SELLER, json.writeValueAsString(saved.seller()), by);
        platform.put(BillingLimits.FREE, json.writeValueAsString(limits), by);
        records.record("billing.settings_changed", "billing_settings", by, null);
        return saved;
    }

    static Text atMost(int most) {
        return Text.of(Message.AT_MOST, Map.of("most", most));
    }
}
