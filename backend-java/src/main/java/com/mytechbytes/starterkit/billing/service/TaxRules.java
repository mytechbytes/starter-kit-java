package com.mytechbytes.starterkit.billing.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.mytechbytes.starterkit.billing.dto.BillingInputs;
import com.mytechbytes.starterkit.billing.dto.BillingViews.State;
import com.mytechbytes.starterkit.billing.dto.BillingViews.TaxLine;

/** How tax is worked out: one rate on every invoice, or India's GST, which depends on where the buyer is. */
public final class TaxRules {

    public static final String SINGLE = "single";
    public static final String GST = "gst";
    static final String INDIA = "IN";

    /** India's states and union territories, by their GST code. */
    public static final List<State> STATES = List.of(new State("01", "Jammu and Kashmir"),
            new State("02", "Himachal Pradesh"), new State("03", "Punjab"), new State("04", "Chandigarh"),
            new State("05", "Uttarakhand"), new State("06", "Haryana"), new State("07", "Delhi"),
            new State("08", "Rajasthan"), new State("09", "Uttar Pradesh"), new State("10", "Bihar"),
            new State("11", "Sikkim"), new State("12", "Arunachal Pradesh"), new State("13", "Nagaland"),
            new State("14", "Manipur"), new State("15", "Mizoram"), new State("16", "Tripura"),
            new State("17", "Meghalaya"), new State("18", "Assam"), new State("19", "West Bengal"),
            new State("20", "Jharkhand"), new State("21", "Odisha"), new State("22", "Chhattisgarh"),
            new State("23", "Madhya Pradesh"), new State("24", "Gujarat"),
            new State("26", "Dadra and Nagar Haveli and Daman and Diu"), new State("27", "Maharashtra"),
            new State("29", "Karnataka"), new State("30", "Goa"), new State("31", "Lakshadweep"),
            new State("32", "Kerala"), new State("33", "Tamil Nadu"), new State("34", "Puducherry"),
            new State("35", "Andaman and Nicobar Islands"), new State("36", "Telangana"),
            new State("37", "Andhra Pradesh"), new State("38", "Ladakh"), new State("97", "Other Territory"));

    // Where the state's share of the tax is a union territory's own.
    private static final List<String> UNION = List.of("04", "26", "31", "35", "38", "97");

    private TaxRules() {
    }

    static Optional<State> state(String code) {
        return STATES.stream().filter(s -> s.code().equals(code)).findFirst();
    }

    /** What the tax on an amount comes to, and what an invoice says about it. */
    record Assessed(String label, int rateBps, long minor, List<TaxLine> lines, String place, String code,
            String note) {
    }

    /**
     * Works out the tax on {@code net}. With GST a buyer in the seller's own state pays it in two halves, one in another
     * state pays it as one, and one abroad pays none. The rate of an invoice to a buyer abroad is kept while it is a
     * draft, so that it can be moved back, and is none once it is issued.
     */
    static Assessed assess(BillingInputs.Settings settings, BillingInputs.Details team, long net, String label,
            int rateBps, boolean issuing) {
        var rule = settings.tax();
        if (!GST.equals(rule.mode())) {
            return new Assessed(label, rateBps, Money.tax(net, rateBps), List.of(), "", "", "");
        }
        if (!team.country().isEmpty() && !team.country().equals(INDIA)) {
            return new Assessed("GST", issuing ? 0 : rateBps, 0, List.of(),
                    "Outside India (" + team.country() + ")", rule.sac(), rule.exportNote());
        }
        var home = settings.seller().state();
        var place = team.state().isEmpty() ? home : team.state();
        var found = state(place);
        var lines = new ArrayList<TaxLine>();
        if (place.equals(home)) {
            part(lines, "CGST", rateBps / 2, net);
            part(lines, UNION.contains(place) ? "UTGST" : "SGST", rateBps - rateBps / 2, net);
        } else {
            part(lines, "IGST", rateBps, net);
        }
        return new Assessed("GST", rateBps, lines.stream().mapToLong(TaxLine::minor).sum(), lines,
                found.map(s -> s.code() + " " + s.name()).orElse(""), rule.sac(), "");
    }

    private static void part(List<TaxLine> lines, String label, int rate, long net) {
        if (rate > 0) {
            lines.add(new TaxLine(label, rate, Money.tax(net, rate)));
        }
    }
}
