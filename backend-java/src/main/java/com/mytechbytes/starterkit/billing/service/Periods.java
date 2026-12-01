package com.mytechbytes.starterkit.billing.service;

import java.time.LocalDate;

/** The days a subscription's periods begin on. */
final class Periods {

    static final String MONTHLY = "month";
    static final String YEARLY = "year";
    static final String ONCE = "once";

    private Periods() {
    }

    /**
     * The first day after the period starting on {@code start}, of a subscription begun on {@code began}. Counted from
     * the beginning, so that a month that started on the 31st returns to it after a shorter one. Null for a plan paid
     * once.
     */
    static LocalDate end(String interval, LocalDate began, LocalDate start) {
        var step = switch (interval) {
            case MONTHLY -> 1;
            case YEARLY -> 12;
            default -> 0;
        };
        if (step == 0) {
            return null;
        }
        var passed = (start.getYear() - began.getYear()) * 12 + start.getMonthValue() - began.getMonthValue();
        // plusMonths stays at the end of a shorter month: 31 January and one month is the end of February.
        return began.plusMonths(passed + (long) step);
    }
}
