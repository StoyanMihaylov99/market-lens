package com.service.market_lens.metrics;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PeriodsTest {

    private static LocalDate date(String value) {
        return value == null ? null : LocalDate.parse(value);
    }

    @ParameterizedTest(name = "{0} after {1}: {2}")
    @CsvSource(nullValues = "null", value = {
            "2026-09-30, 2026-06-30, true",    // 92 days
            "2026-03-31, 2025-12-31, true",    // 90 days
            "2026-04-11, 2026-01-03, true",    // 98-day quarter of a 53-week year
            "2026-09-30, 2026-09-30, false",   // duplicate
            "2026-09-30, 2026-03-31, false",   // quarter missing
            "2026-06-30, 2026-09-30, false",   // wrong order
            "null, 2026-06-30, false",
            "2026-09-30, null, false"})
    void consecutiveQuarters(String newer, String older, boolean expected) {
        assertThat(Periods.consecutiveQuarters(date(newer), date(older))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} after {1}: {2}")
    @CsvSource(nullValues = "null", value = {
            "2026-09-30, 2025-09-30, true",
            "2028-03-31, 2027-03-31, true",    // leap year: 366 days
            "2026-09-26, 2025-09-27, true",    // 52-week year: 364 days
            "2026-10-03, 2025-09-27, true",    // 53-week year: 371 days
            "2026-09-30, 2026-06-30, false",
            "2026-09-30, 2024-09-30, false",
            "null, 2025-09-30, false"})
    void oneYearApart(String newer, String older, boolean expected) {
        assertThat(Periods.oneYearApart(date(newer), date(older))).isEqualTo(expected);
    }
}
