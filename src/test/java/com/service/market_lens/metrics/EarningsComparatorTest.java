package com.service.market_lens.metrics;

import com.service.market_lens.marketdata.EarningsReport;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EarningsComparatorTest {

    private static final EarningsThresholds THRESHOLDS =
            new EarningsThresholds(new BigDecimal("0.02"), new BigDecimal("0.05"), new BigDecimal("0.05"));

    private static @Nullable BigDecimal d(@Nullable String value) {
        return value == null ? null : new BigDecimal(value);
    }

    /** Values as strings ({@code null} = missing); revenue and net income in plain units. */
    private static EarningsReport report(String periodEnd, @Nullable String eps, @Nullable String estimate,
                                         @Nullable String revenue, @Nullable String netIncome) {
        LocalDate end = LocalDate.parse(periodEnd);
        return new EarningsReport("TEST", end.plusDays(30), end, null, null,
                d(eps), d(estimate), d(revenue), null, d(netIncome));
    }

    private static EarningsComparison compare(EarningsReport... reports) {
        return EarningsComparator.compare(List.of(reports), THRESHOLDS);
    }

    @Nested
    class QuarterOverQuarter {

        @Test
        void comparesLatestWithPreviousQuarter() {
            EarningsComparison c = compare(
                    report("2026-09-30", "1.10", "1.00", "1100", "110"),
                    report("2026-06-30", "1.00", "1.00", "1000", "100"));

            assertThat(c.latest().periodEnd()).isEqualTo(LocalDate.of(2026, 9, 30));
            assertThat(c.previous().periodEnd()).isEqualTo(LocalDate.of(2026, 6, 30));
            assertThat(c.revenueGrowthQoQ()).isEqualTo(d("0.1000"));
            assertThat(c.epsGrowthQoQ()).isEqualTo(d("0.1000"));
            assertThat(c.netIncomeGrowthQoQ()).isEqualTo(d("0.1000"));
        }

        @ParameterizedTest(name = "previous {0} → growth undefined")
        @CsvSource({"0", "-50"})
        void zeroOrNegativePreviousValueGivesNoGrowth(String previous) {
            EarningsComparison c = compare(
                    report("2026-09-30", "1", "1", "100", "10"),
                    report("2026-06-30", previous, "1", previous, previous));
            assertThat(c.revenueGrowthQoQ()).isNull();
            assertThat(c.epsGrowthQoQ()).isNull();
            assertThat(c.netIncomeGrowthQoQ()).isNull();
        }

        @Test
        void missingValuesGiveNoGrowth() {
            EarningsComparison c = compare(
                    report("2026-09-30", null, null, null, null),
                    report("2026-06-30", "1", "1", "100", "10"));
            assertThat(c.revenueGrowthQoQ()).isNull();
            assertThat(c.epsGrowthQoQ()).isNull();
            assertThat(c.netIncomeGrowthQoQ()).isNull();
        }

        @Test
        void quartersThatAreNotConsecutiveAreNotCompared() {
            // 2026-06-30 missing: comparing September with March would not be quarter over quarter
            EarningsComparison c = compare(
                    report("2026-09-30", "2", "1", "200", "20"),
                    report("2026-03-31", "1", "1", "100", "-10"));
            assertThat(c.previous()).isNotNull();
            assertThat(c.revenueGrowthQoQ()).isNull();
            assertThat(c.notableChanges()).isEmpty();
            assertThat(c.epsSurprise()).isEqualTo(d("1.0000")); // the latest release's own surprise still counts
        }

        @Test
        void unknownPeriodEndIsNotCompared() {
            EarningsReport noPeriod = new EarningsReport("TEST", LocalDate.of(2026, 7, 30), null, null, null,
                    d("1"), d("1"), d("100"), null, d("10"));
            assertThat(compare(report("2026-09-30", "1", "1", "110", "11"), noPeriod).revenueGrowthQoQ()).isNull();
        }
    }

    @Nested
    class Surprise {

        @ParameterizedTest(name = "actual {0} vs estimate {1} → {2} {3}")
        @CsvSource(nullValues = "null", value = {
                "1.04, 1.00, 0.0400, BEAT",      // proves fraction units: 4% beats a 0.02 (2%) band
                "1.03, 1.00, 0.0300, BEAT",
                "1.02, 1.00, 0.0200, INLINE",    // band is inclusive
                "1.00, 1.00, 0.0000, INLINE",
                "0.98, 1.00, -0.0200, INLINE",
                "0.97, 1.00, -0.0300, MISS",
                "-0.12, -0.07, -0.7143, MISS",   // negative estimate: divided by |estimate|, so a bigger loss is a miss
                "-0.05, -0.07, 0.2857, BEAT",
                "1.00, 0, null, UNKNOWN",        // zero estimate: no division, no exception
                "1.00, null, null, UNKNOWN",
                "null, 1.00, null, UNKNOWN"})
        void epsSurpriseAndOutcome(String actual, String estimate, String surprise, SurpriseOutcome outcome) {
            EarningsComparison c = compare(report("2026-09-30", actual, estimate, "100", "10"));
            assertThat(c.epsSurprise()).isEqualTo(d(surprise));
            assertThat(c.epsOutcome()).isEqualTo(outcome);
        }

        @Test
        void revenueSurpriseNeedsAnEstimate() {
            LocalDate end = LocalDate.of(2026, 9, 30);
            EarningsReport withEstimate = new EarningsReport("TEST", end.plusDays(30), end, null, null,
                    d("1"), d("1"), d("103"), d("100"), d("10"));
            EarningsComparison c = EarningsComparator.compare(List.of(withEstimate), THRESHOLDS);
            assertThat(c.revenueSurprise()).isEqualTo(d("0.0300"));
            assertThat(c.revenueOutcome()).isEqualTo(SurpriseOutcome.BEAT);

            EarningsComparison none = compare(report("2026-09-30", "1", "1", "103", "10"));
            assertThat(none.revenueSurprise()).isNull();
            assertThat(none.revenueOutcome()).isEqualTo(SurpriseOutcome.UNKNOWN);
        }
    }

    @Nested
    class FewReports {

        @Test
        void noReportsGiveAnEmptyComparison() {
            EarningsComparison c = EarningsComparator.compare(List.of(), THRESHOLDS);
            assertThat(c.latest()).isNull();
            assertThat(c.previous()).isNull();
            assertThat(c.revenueGrowthQoQ()).isNull();
            assertThat(c.epsSurprise()).isNull();
            assertThat(c.epsOutcome()).isEqualTo(SurpriseOutcome.UNKNOWN);
            assertThat(c.revenueOutcome()).isEqualTo(SurpriseOutcome.UNKNOWN);
            assertThat(c.notableChanges()).isEmpty();
        }

        @Test
        void singleReportHasSurpriseButNoComparison() {
            EarningsComparison c = compare(report("2026-09-30", "1.10", "1.00", "100", "10"));
            assertThat(c.latest()).isNotNull();
            assertThat(c.previous()).isNull();
            assertThat(c.revenueGrowthQoQ()).isNull();
            assertThat(c.epsOutcome()).isEqualTo(SurpriseOutcome.BEAT);
            assertThat(c.notableChanges()).isEmpty();
        }
    }

    @Nested
    class NotableChanges {

        @Test
        void marginSwingAtOrAboveThresholdIsNotable() {
            // margin 10% → 15%: +5 pp, exactly the threshold
            EarningsComparison up = compare(
                    report("2026-09-30", "1", "1", "1000", "150"),
                    report("2026-06-30", "1", "1", "1000", "100"));
            assertThat(up.notableChanges()).containsExactly(new NotableChange(
                    NotableChange.Type.NET_MARGIN_UP, d("0.1000"), d("0.1500")));

            EarningsComparison down = compare(
                    report("2026-09-30", "1", "1", "1000", "40"),
                    report("2026-06-30", "1", "1", "1000", "100"));
            assertThat(down.notableChanges()).extracting(NotableChange::type)
                    .containsExactly(NotableChange.Type.NET_MARGIN_DOWN);
        }

        @Test
        void smallMarginChangeIsNotNotable() {
            EarningsComparison c = compare(
                    report("2026-09-30", "1", "1", "1000", "149"),
                    report("2026-06-30", "1", "1", "1000", "100"));
            assertThat(c.notableChanges()).isEmpty();
        }

        @Test
        void netIncomeSignFlips() {
            // revenue large enough that the margin change stays below 5 pp, so only the sign flip shows
            EarningsComparison positive = compare(
                    report("2026-09-30", "1", "1", "100000", "10"),
                    report("2026-06-30", "1", "1", "100000", "-10"));
            assertThat(positive.notableChanges()).containsExactly(new NotableChange(
                    NotableChange.Type.NET_INCOME_TURNED_POSITIVE, d("-10"), d("10")));

            EarningsComparison negative = compare(
                    report("2026-09-30", "1", "1", "100000", "0"),
                    report("2026-06-30", "1", "1", "100000", "10"));
            assertThat(negative.notableChanges()).extracting(NotableChange::type)
                    .containsExactly(NotableChange.Type.NET_INCOME_TURNED_NEGATIVE);

            EarningsComparison unknownPrevious = compare(
                    report("2026-09-30", "1", "1", "100000", "10"),
                    report("2026-06-30", "1", "1", "100000", null));
            assertThat(unknownPrevious.notableChanges()).isEmpty();

            EarningsComparison stillLoss = compare(
                    report("2026-09-30", "1", "1", "100000", "-5"),
                    report("2026-06-30", "1", "1", "100000", "-10"));
            assertThat(stillLoss.notableChanges()).isEmpty();
        }

        /** Two years of quarters with the given revenues, newest first; margins stay constant. */
        private static List<EarningsReport> quarters(String... revenues) {
            List<EarningsReport> reports = new ArrayList<>();
            LocalDate end = LocalDate.of(2026, 9, 30);
            for (String revenue : revenues) {
                reports.add(report(end.toString(), "1", "1", revenue,
                        new BigDecimal(revenue).movePointLeft(1).toPlainString()));
                end = end.withDayOfMonth(1).minusMonths(2).minusDays(1); // previous quarter end
            }
            return reports;
        }

        @Test
        void yearOverYearGrowthAccelerationIsNotable() {
            // latest 120 vs 100 a year ago = +20%; previous 105 vs 100 = +5% → +15 pp
            List<EarningsReport> reports = quarters("120", "105", "100", "100", "100", "100");
            EarningsComparison c = EarningsComparator.compare(reports, THRESHOLDS);
            assertThat(c.notableChanges()).containsExactly(new NotableChange(
                    NotableChange.Type.REVENUE_GROWTH_ACCELERATED, d("0.0500"), d("0.2000")));
        }

        @Test
        void yearOverYearGrowthDecelerationIsNotable() {
            List<EarningsReport> reports = quarters("100", "120", "100", "100", "100", "100");
            EarningsComparison c = EarningsComparator.compare(reports, THRESHOLDS);
            assertThat(c.notableChanges()).extracting(NotableChange::type)
                    .containsExactly(NotableChange.Type.REVENUE_GROWTH_DECELERATED);
        }

        @Test
        void seasonalQuarterOverQuarterSwingIsNotMistakenForDeceleration() {
            // holiday-quarter pattern repeated each year: big QoQ drop, but YoY growth is a steady 10%
            List<EarningsReport> reports = quarters("110", "165", "110", "110", "100", "150", "100", "100");
            EarningsComparison c = EarningsComparator.compare(reports, THRESHOLDS);
            assertThat(c.revenueGrowthQoQ()).isEqualTo(d("-0.3333"));
            assertThat(c.notableChanges()).isEmpty();
        }

        @Test
        void withoutTheYearAgoQuartersThereIsNoGrowthComparison() {
            List<EarningsReport> reports = quarters("200", "100", "100", "100");
            assertThat(EarningsComparator.compare(reports, THRESHOLDS).notableChanges()).isEmpty();
        }
    }

    @Nested
    class AlignTo {

        private final EarningsReport newer = report("2026-12-31", "3", "2", null, null);
        private final EarningsReport covered = report("2026-09-30", "2", "2", "100", "10");
        private final EarningsReport older = report("2026-06-30", "1", "1", "90", "9");

        @Test
        void dropsReleasesTheStatementsDoNotCoverYet() {
            assertThat(EarningsComparator.alignTo(List.of(newer, covered, older), LocalDate.of(2026, 9, 30)))
                    .containsExactly(covered, older);
        }

        @Test
        void keepsEverythingWhenStatementsAreUpToDate() {
            assertThat(EarningsComparator.alignTo(List.of(covered, older), LocalDate.of(2026, 9, 30)))
                    .containsExactly(covered, older);
        }

        @Test
        void withoutStatementsNothingIsDropped() {
            assertThat(EarningsComparator.alignTo(List.of(newer, covered), null)).containsExactly(newer, covered);
        }

        @Test
        void releasesWithoutPeriodEndCannotBePlacedAndAreDropped() {
            EarningsReport noPeriod = new EarningsReport("TEST", LocalDate.of(2026, 10, 30), null, null, null,
                    d("1"), d("1"), null, null, null);
            assertThat(EarningsComparator.alignTo(List.of(noPeriod, covered), LocalDate.of(2026, 9, 30)))
                    .containsExactly(covered);
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"0", "-0.02"})
    void thresholdsMustBePositive(String value) {
        BigDecimal ok = new BigDecimal("0.05");
        BigDecimal bad = new BigDecimal(value);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new EarningsThresholds(bad, ok, ok))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("surpriseBand");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new EarningsThresholds(ok, ok, bad))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("growthChange");
    }

    /** Recorded fixtures; expected values hand-calculated from the figures in the comments. */
    @Nested
    class Golden {

        @Test
        void apple() {
            EarningsComparison c = EarningsComparator.compare(AlphaVantageFixtures.earnings("AAPL", 8), THRESHOLDS);
            assertThat(c.latest().periodEnd()).isEqualTo(LocalDate.of(2026, 9, 30));
            assertThat(c.previous().periodEnd()).isEqualTo(LocalDate.of(2026, 6, 30));
            assertThat(c.revenueGrowthQoQ()).isEqualTo(d("0.0462"));    // 114,477 / 109,417 − 1
            assertThat(c.netIncomeGrowthQoQ()).isEqualTo(d("0.0310"));  // 30,711 / 29,789 − 1
            assertThat(c.epsGrowthQoQ()).isEqualTo(d("0.0149"));        // 2.05 / 2.02 − 1
            assertThat(c.epsSurprise()).isEqualTo(d("0.0354"));         // (2.05 − 1.98) / 1.98
            assertThat(c.epsOutcome()).isEqualTo(SurpriseOutcome.BEAT);
            assertThat(c.revenueOutcome()).isEqualTo(SurpriseOutcome.UNKNOWN); // no revenue estimates on the free tier
            // margin 26.83% vs 27.23%; YoY growth 11.72% vs 16.36% (−4.64 pp, under the 5 pp threshold)
            assertThat(c.notableChanges()).isEmpty();
        }

        @Test
        void plugPower() {
            EarningsComparison c = EarningsComparator.compare(AlphaVantageFixtures.earnings("PLUG", 8), THRESHOLDS);
            assertThat(c.revenueGrowthQoQ()).isEqualTo(d("0.1251"));    // 200,602 / 178,299 − 1
            assertThat(c.netIncomeGrowthQoQ()).isNull();                // from a loss: undefined
            assertThat(c.epsGrowthQoQ()).isNull();                      // previous EPS −0.07
            assertThat(c.epsSurprise()).isEqualTo(d("-0.7143"));        // (−0.12 − −0.07) / 0.07
            assertThat(c.epsOutcome()).isEqualTo(SurpriseOutcome.MISS);
            assertThat(c.notableChanges()).containsExactly(
                    // 99,766 / 200,602 vs −188,207 / 178,299
                    new NotableChange(NotableChange.Type.NET_MARGIN_UP, d("-1.0556"), d("0.4973")),
                    new NotableChange(NotableChange.Type.NET_INCOME_TURNED_POSITIVE,
                            d("-188207000"), d("99766000")),
                    // YoY: 200,602 / 177,055 − 1 = 13.30% vs 178,299 / 173,970 − 1 = 2.49%
                    new NotableChange(NotableChange.Type.REVENUE_GROWTH_ACCELERATED, d("0.0249"), d("0.1330")));
        }
    }
}
