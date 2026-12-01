package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.entity.BillingDetails;
import com.mytechbytes.starterkit.billing.repository.BillingDetailsRepository;
import com.mytechbytes.starterkit.common.access.Permissions;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who a team's invoices are made out to, as the team says. Invoices already issued keep what they said. */
@Service
@Transactional
public class BillingDetailsService {

    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");
    private static final Pattern GSTIN =
            Pattern.compile("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]");

    private final BillingDetailsRepository details;
    private final BillingTeams teams;
    private final BillingRecords records;
    private final Permissions permissions;
    private final Clock clock;

    BillingDetailsService(BillingDetailsRepository details, BillingTeams teams, BillingRecords records,
            Permissions permissions, Clock clock) {
        this.details = details;
        this.teams = teams;
        this.records = records;
        this.permissions = permissions;
        this.clock = clock;
    }

    /** A team's details; all empty for one that has given none. */
    @Transactional(readOnly = true)
    public BillingInputs.Details of(UUID teamId) {
        return details.findById(teamId)
                .map(d -> new BillingInputs.Details(d.legalName(), d.address(), d.country(), d.stateCode(), d.taxId()))
                .orElseGet(() -> new BillingInputs.Details("", "", "", "", ""));
    }

    public BillingInputs.Details save(UUID by, UUID teamId, BillingInputs.Details in) {
        permissions.requireInTeam(by, teamId, "team:billing.details.update");
        var problems = new LinkedHashMap<String, Text>();
        var legalName = Checks.trimmed(in.legalName());
        var address = Checks.trimmed(in.address());
        if (Checks.longerThan(legalName, 100)) {
            problems.put("legalName", BillingSettings.atMost(100));
        }
        if (Checks.longerThan(address, 300)) {
            problems.put("address", BillingSettings.atMost(300));
        }
        var country = Checks.trimmed(in.country()).toUpperCase(Locale.ROOT);
        var state = Checks.trimmed(in.state());
        if (!country.isEmpty() && !COUNTRY.matcher(country).matches()) {
            problems.put("country", Text.of(Message.CHOOSE_COUNTRY));
        }
        var indian = country.equals(TaxRules.INDIA);
        if (!indian) {
            state = "";
        } else if (!state.isEmpty() && TaxRules.state(state).isEmpty()) {
            problems.put("state", Text.of(BillingMessage.CHOOSE_STATE));
        }
        var taxId = Checks.trimmed(in.taxId());
        if (Checks.longerThan(taxId, 30)) {
            problems.put("taxId", BillingSettings.atMost(30));
        } else if (indian && !taxId.isEmpty()) {
            taxId = taxId.toUpperCase(Locale.ROOT);
            if (!GSTIN.matcher(taxId).matches()) {
                problems.put("taxId", Text.of(BillingMessage.GSTIN_FORM));
            } else if (state.isEmpty()) {
                problems.put("state", Text.of(BillingMessage.GSTIN_STATE));
            } else if (!taxId.startsWith(state)) {
                problems.put("taxId", Text.of(BillingMessage.GSTIN_OTHER_STATE));
            }
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        teams.hold(teamId).orElseThrow(ApiException::notFound);
        var kept = details.findById(teamId).orElseGet(() -> new BillingDetails(teamId));
        kept.write(legalName, address, country, state, taxId, by, clock.instant());
        details.save(kept);
        records.record("billing.details_updated", "team", teamId, teamId);
        return new BillingInputs.Details(legalName, address, country, state, taxId);
    }
}
