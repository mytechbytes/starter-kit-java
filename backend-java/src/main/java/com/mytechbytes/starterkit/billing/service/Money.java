package com.mytechbytes.starterkit.billing.service;

import java.util.List;
import java.util.Optional;

import com.mytechbytes.starterkit.billing.dto.BillingViews.Currency;

/** Amounts: whole numbers of a currency's smallest unit, never fractions. */
public final class Money {

    private Money() {
    }

    /** The most a price, a line or an invoice may come to: far from what a number can hold, so sums cannot overflow. */
    public static final long MOST = 1_000_000_000_000L;

    public static final List<Currency> CURRENCIES = List.of(new Currency("AED", "UAE dirham", 2),
            new Currency("AUD", "Australian dollar", 2), new Currency("BHD", "Bahraini dinar", 3),
            new Currency("BRL", "Brazilian real", 2), new Currency("CAD", "Canadian dollar", 2),
            new Currency("CHF", "Swiss franc", 2), new Currency("CNY", "Chinese yuan", 2),
            new Currency("EUR", "Euro", 2), new Currency("GBP", "Pound sterling", 2),
            new Currency("HKD", "Hong Kong dollar", 2), new Currency("INR", "Indian rupee", 2),
            new Currency("JPY", "Japanese yen", 0), new Currency("KRW", "South Korean won", 0),
            new Currency("KWD", "Kuwaiti dinar", 3), new Currency("NZD", "New Zealand dollar", 2),
            new Currency("SAR", "Saudi riyal", 2), new Currency("SEK", "Swedish krona", 2),
            new Currency("SGD", "Singapore dollar", 2), new Currency("USD", "US dollar", 2),
            new Currency("ZAR", "South African rand", 2));

    public static Optional<Currency> currency(String code) {
        return CURRENCIES.stream().filter(c -> c.code().equals(code)).findFirst();
    }

    /** Such as "USD 1,234.50". */
    public static String format(long minor, String code) {
        var places = currency(code).map(Currency::digits).orElse(2);
        var sign = minor < 0 ? "-" : "";
        var digits = new StringBuilder(Long.toString(Math.abs(minor)));
        while (digits.length() < places + 1) {
            digits.insert(0, '0');
        }
        var whole = digits.substring(0, digits.length() - places);
        var grouped = new StringBuilder();
        for (var i = 0; i < whole.length(); i++) {
            if (i > 0 && (whole.length() - i) % 3 == 0) {
                grouped.append(',');
            }
            grouped.append(whole.charAt(i));
        }
        return code + " " + sign + grouped + (places == 0 ? "" : "." + digits.substring(digits.length() - places));
    }

    /** Tax on an amount at a rate in hundredths of a percent, with halves rounded up. */
    public static long tax(long amount, int rateBps) {
        return (amount * rateBps + 5_000) / 10_000;
    }
}
