package com.mytechbytes.starterkit.billing.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;

class BillingMathTest {

    @Test
    void writesAmountsAsPeopleReadThem() {
        assertThat(Money.format(0, "USD")).isEqualTo("USD 0.00");
        assertThat(Money.format(5, "USD")).isEqualTo("USD 0.05");
        assertThat(Money.format(123450, "USD")).isEqualTo("USD 1,234.50");
        assertThat(Money.format(100000000, "INR")).isEqualTo("INR 1,000,000.00");
        assertThat(Money.format(-250, "EUR")).isEqualTo("EUR -2.50");
        assertThat(Money.format(1500, "JPY")).isEqualTo("JPY 1,500");
        assertThat(Money.format(1500, "KWD")).isEqualTo("KWD 1.500");
        assertThat(Money.format(7, "BHD")).isEqualTo("BHD 0.007");
        assertThat(Money.format(Money.MOST, "USD")).isEqualTo("USD 10,000,000,000.00");
    }

    @Test
    void roundsHalvesOfTaxUp() {
        assertThat(Money.tax(10000, 1800)).isEqualTo(1800);
        assertThat(Money.tax(1, 5000)).isEqualTo(1);
        assertThat(Money.tax(1, 4999)).isZero();
        assertThat(Money.tax(333, 750)).isEqualTo(25);
        assertThat(Money.tax(999, 0)).isZero();
        assertThat(Money.tax(Money.MOST, 10000)).isEqualTo(Money.MOST);
    }

    @Test
    void keepsAPeriodsDay() {
        // Month by month from the end of January, through February and back.
        var began = LocalDate.parse("2027-01-31");
        var start = began;
        var got = new ArrayList<String>();
        for (var i = 0; i < 5; i++) {
            start = Periods.end(Periods.MONTHLY, began, start);
            got.add(start.toString());
        }
        assertThat(got).containsExactly("2027-02-28", "2027-03-31", "2027-04-30", "2027-05-31", "2027-06-30");
        var leap = LocalDate.parse("2028-02-29");
        var next = Periods.end(Periods.YEARLY, leap, leap);
        for (var i = 0; i < 3; i++) {
            next = Periods.end(Periods.YEARLY, leap, next);
        }
        assertThat(next).isEqualTo(LocalDate.parse("2032-02-29"));
        assertThat(Periods.end(Periods.ONCE, began, began)).isNull();
    }
}
