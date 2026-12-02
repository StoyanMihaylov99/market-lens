package com.service.market_lens.metrics;

import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Calendar checks on fiscal period ends, so comparisons only ever pair the periods they claim to pair. */
final class Periods {

    /**
     * Calendar quarters are 89–92 days apart; 52/53-week fiscal years have 91-day quarters and a 98-day one in a
     * 53-week year. A missing quarter makes a gap of about 180 days, a duplicated one a gap of 0.
     */
    static final long MIN_QUARTER_DAYS = 80;
    static final long MAX_QUARTER_DAYS = 105;

    /** 365/366 days, or 364/371 for 52/53-week fiscal years. */
    static final long MIN_YEAR_DAYS = 350;
    static final long MAX_YEAR_DAYS = 380;

    private Periods() {
    }

    /** {@code older} is the quarter directly before {@code newer}. */
    static boolean consecutiveQuarters(@Nullable LocalDate newer, @Nullable LocalDate older) {
        return daysBetween(newer, older, MIN_QUARTER_DAYS, MAX_QUARTER_DAYS);
    }

    /** {@code older} is the same fiscal quarter one year before {@code newer}. */
    static boolean oneYearApart(@Nullable LocalDate newer, @Nullable LocalDate older) {
        return daysBetween(newer, older, MIN_YEAR_DAYS, MAX_YEAR_DAYS);
    }

    private static boolean daysBetween(@Nullable LocalDate newer, @Nullable LocalDate older, long min, long max) {
        if (newer == null || older == null) {
            return false;
        }
        long days = ChronoUnit.DAYS.between(older, newer);
        return days >= min && days <= max;
    }
}
