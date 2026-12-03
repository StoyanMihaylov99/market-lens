package com.service.market_lens.metrics;

import com.service.market_lens.marketdata.DailyClose;
import com.service.market_lens.marketdata.IndexSnapshot;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MarketContextEngineTest {

    /** Same values as market-context.yaml. */
    static final MarketThresholds THRESHOLDS =
            new MarketThresholds(new BigDecimal("0.01"), 20, new BigDecimal("0.15"), new BigDecimal("0.25"));

    private static final LocalDate DAY = LocalDate.of(2026, 11, 19);

    /** Closes newest first, one trading day apart. */
    private static List<DailyClose> closes(String... newestFirst) {
        List<DailyClose> history = new ArrayList<>();
        for (int i = 0; i < newestFirst.length; i++) {
            history.add(new DailyClose(DAY.minusDays(i), new BigDecimal(newestFirst[i])));
        }
        return history;
    }

    private static IndexMetrics index(String symbol, @Nullable Trend trend, @Nullable VolatilityLevel level,
                                      @Nullable LocalDate asOf) {
        return new IndexMetrics(symbol, null, asOf, BigDecimal.TEN, null, null, null, null, null, null, trend, level);
    }

    @Nested
    class Volatility {

        @Test
        void knownSeries() {
            // returns +1%, −1%: mean 0, sample variance 0.0002, × 252 = 0.0504, √ = 0.22450
            assertThat(MarketContextEngine.annualizedVolatility(closes("99.99", "101", "100"), 2))
                    .isEqualByComparingTo("0.2245");
        }

        @Test
        void flatPricesHaveZeroVolatility() {
            assertThat(MarketContextEngine.annualizedVolatility(closes("50", "50", "50", "50"), 3))
                    .isEqualByComparingTo("0");
        }

        @Test
        void usesOnlyTheNewestWindow() {
            // the jump from 10 to 100 is older than the 2 newest returns
            assertThat(MarketContextEngine.annualizedVolatility(closes("99.99", "101", "100", "10"), 2))
                    .isEqualByComparingTo("0.2245");
        }

        @Test
        void nullWithoutWindowPlusOneCloses() {
            assertThat(MarketContextEngine.annualizedVolatility(closes("99.99", "101"), 2)).isNull();
            assertThat(MarketContextEngine.annualizedVolatility(List.of(), 2)).isNull();
        }

        @Test
        void nullForNonPositiveClose() {
            assertThat(MarketContextEngine.annualizedVolatility(closes("99.99", "0", "100"), 2)).isNull();
        }

        @ParameterizedTest
        @CsvSource({"0.1499, LOW", "0.15, MODERATE", "0.2499, MODERATE", "0.25, HIGH", "0.9, HIGH"})
        void levelBoundaries(String volatility, VolatilityLevel expected) {
            assertThat(MarketContextEngine.volatilityLevel(new BigDecimal(volatility), THRESHOLDS)).isEqualTo(expected);
        }

        @Test
        void noLevelWithoutVolatility() {
            assertThat(MarketContextEngine.volatilityLevel(null, THRESHOLDS)).isNull();
        }
    }

    @Nested
    class TrendLabel {

        private static final BigDecimal BAND = new BigDecimal("0.01");

        @ParameterizedTest(name = "50d {0}, 200d {1} → {2}")
        @CsvSource(nullValues = "-", value = {
                "0.0101, 0.05, UPTREND",
                "0.01, 0.05, SIDEWAYS",       // exactly at the band is not "above"
                "-0.0101, -0.2, DOWNTREND",
                "-0.01, -0.2, SIDEWAYS",
                "0.03, -0.03, SIDEWAYS",      // above the 50-day, below the 200-day
                "0.03, -, UPTREND",           // only one average known
                "-, -0.03, DOWNTREND",
                "0, 0, SIDEWAYS"})
        void boundaries(@Nullable String fromFifty, @Nullable String fromTwoHundred, Trend expected) {
            assertThat(MarketContextEngine.trend(decimal(fromFifty), decimal(fromTwoHundred), BAND)).isEqualTo(expected);
        }

        @Test
        void unknownWithoutAnyAverage() {
            assertThat(MarketContextEngine.trend(null, null, BAND)).isNull();
        }

        @Test
        void zeroBandMeansAnyDistanceCounts() {
            assertThat(MarketContextEngine.trend(new BigDecimal("0.0001"), new BigDecimal("0.0001"), BigDecimal.ZERO))
                    .isEqualTo(Trend.UPTREND);
        }

        private static @Nullable BigDecimal decimal(@Nullable String value) {
            return value == null ? null : new BigDecimal(value);
        }
    }

    @Nested
    class Analyze {

        @Test
        void goldenSpy() {
            // recorded 2026-11-20 (free tier): 100 closes, newest 2026-11-19; values cross-checked in Python
            IndexMetrics spy = MarketContextEngine.analyze(AlphaVantageFixtures.indexSnapshot("SPY"), "S&P 500 (SPY)",
                    THRESHOLDS);

            assertThat(spy.symbol()).isEqualTo("SPY");
            assertThat(spy.name()).isEqualTo("S&P 500 (SPY)");
            assertThat(spy.asOf()).isEqualTo(LocalDate.of(2026, 11, 19));
            assertThat(spy.price()).isEqualByComparingTo("715.87");
            assertThat(spy.changePercent()).isEqualByComparingTo("-0.0196");
            assertThat(spy.fiftyDayAverage()).isEqualByComparingTo("761.6694");
            assertThat(spy.twoHundredDayAverage()).isEqualByComparingTo("730.2056");
            assertThat(spy.distanceFromFiftyDay()).isEqualByComparingTo("-0.0601");
            assertThat(spy.distanceFromTwoHundredDay()).isEqualByComparingTo("-0.0196");
            assertThat(spy.volatility()).isEqualByComparingTo("0.2345");
            assertThat(spy.trend()).isEqualTo(Trend.DOWNTREND);
            assertThat(spy.volatilityLevel()).isEqualTo(VolatilityLevel.MODERATE);
        }

        @Test
        void keepsProviderNameWithoutDisplayName() {
            IndexSnapshot snapshot = new IndexSnapshot("^GSPC", "S&P 500", new BigDecimal("100"), null, null, null,
                    List.of());

            IndexMetrics metrics = MarketContextEngine.analyze(snapshot, null, THRESHOLDS);

            assertThat(metrics.name()).isEqualTo("S&P 500");
            assertThat(metrics.asOf()).isNull();
            assertThat(metrics.trend()).isNull();
            assertThat(metrics.volatility()).isNull();
            assertThat(metrics.volatilityLevel()).isNull();
        }

        @Test
        void averagesAreRoundedToFourPlaces() {
            IndexSnapshot snapshot = new IndexSnapshot("SPY", null, new BigDecimal("110"), new BigDecimal("0.012345"),
                    new BigDecimal("100.123456"), new BigDecimal("90.99995"), closes("110", "100"));

            IndexMetrics metrics = MarketContextEngine.analyze(snapshot, null, THRESHOLDS);

            assertThat(metrics.fiftyDayAverage()).isEqualTo(new BigDecimal("100.1235"));
            assertThat(metrics.twoHundredDayAverage()).isEqualTo(new BigDecimal("91.0000"));
            assertThat(metrics.changePercent()).isEqualTo(new BigDecimal("0.0123"));
            assertThat(metrics.trend()).isEqualTo(Trend.UPTREND);
            assertThat(metrics.volatility()).isNull(); // 2 closes, window 20
        }
    }

    @Nested
    class Summarize {

        @Test
        void majorityTrendAndMedianVolatility() {
            MarketContext context = MarketContextEngine.summarize(List.of(
                    index("SPY", Trend.UPTREND, VolatilityLevel.LOW, DAY),
                    index("QQQ", Trend.UPTREND, VolatilityLevel.HIGH, DAY),
                    index("DIA", Trend.SIDEWAYS, VolatilityLevel.MODERATE, DAY.minusDays(1))), List.of());

            assertThat(context.overallTrend()).isEqualTo(Trend.UPTREND);
            assertThat(context.overallVolatility()).isEqualTo(VolatilityLevel.MODERATE);
            assertThat(context.asOf()).isEqualTo(DAY);
            assertThat(context.unavailable()).isEmpty();
            assertThat(context.description())
                    .isEqualTo("The broad market is in an uptrend (2 of 3 indices); volatility is moderate.");
        }

        @Test
        void noMajorityIsSideways() {
            MarketContext context = MarketContextEngine.summarize(List.of(
                    index("SPY", Trend.UPTREND, null, DAY),
                    index("QQQ", Trend.DOWNTREND, null, DAY),
                    index("DIA", Trend.SIDEWAYS, null, DAY)), List.of());

            assertThat(context.overallTrend()).isEqualTo(Trend.SIDEWAYS);
            assertThat(context.overallVolatility()).isNull();
            assertThat(context.description()).isEqualTo(
                    "The broad market shows mixed trends (1 up, 1 down, 1 sideways); volatility is unknown.");
        }

        @Test
        void tieBetweenTwoIsSidewaysAndTheHigherVolatility() {
            MarketContext context = MarketContextEngine.summarize(List.of(
                    index("SPY", Trend.UPTREND, VolatilityLevel.LOW, DAY),
                    index("QQQ", Trend.DOWNTREND, VolatilityLevel.HIGH, DAY)), List.of("DIA"));

            assertThat(context.overallTrend()).isEqualTo(Trend.SIDEWAYS);
            assertThat(context.overallVolatility()).isEqualTo(VolatilityLevel.HIGH);
            assertThat(context.unavailable()).containsExactly("DIA");
            assertThat(context.description()).isEqualTo(
                    "The broad market shows mixed trends (1 up, 1 down, 0 sideways); volatility is high. No data for DIA.");
        }

        @Test
        void unclassifiedIndicesDoNotVote() {
            MarketContext context = MarketContextEngine.summarize(List.of(
                    index("SPY", Trend.DOWNTREND, VolatilityLevel.MODERATE, DAY),
                    index("QQQ", null, null, null)), List.of());

            assertThat(context.overallTrend()).isEqualTo(Trend.DOWNTREND);
            assertThat(context.description())
                    .isEqualTo("The broad market is in a downtrend (1 of 1 index); volatility is moderate.");
        }

        @Test
        void sidewaysMajority() {
            MarketContext context = MarketContextEngine.summarize(List.of(
                    index("SPY", Trend.SIDEWAYS, VolatilityLevel.LOW, DAY),
                    index("QQQ", Trend.SIDEWAYS, VolatilityLevel.LOW, DAY)), List.of());

            assertThat(context.description())
                    .isEqualTo("The broad market is moving sideways (2 of 2 indices); volatility is low.");
        }

        @Test
        void noTrendAtAll() {
            MarketContext context = MarketContextEngine.summarize(List.of(index("SPY", null, null, null)), List.of());

            assertThat(context.overallTrend()).isNull();
            assertThat(context.asOf()).isNull();
            assertThat(context.description()).isEqualTo(
                    "The broad market trend is unknown (not enough price history); volatility is unknown.");
        }

        @Test
        void noIndices() {
            MarketContext context = MarketContextEngine.summarize(List.of(), List.of("SPY", "QQQ"));

            assertThat(context.indices()).isEmpty();
            assertThat(context.description()).isEqualTo("No index data available. No data for SPY, QQQ.");
        }
    }

    @Nested
    class Thresholds {

        @Test
        void rejectsContradictions() {
            BigDecimal band = new BigDecimal("0.01");
            assertThatThrownBy(() -> new MarketThresholds(band, 20, new BigDecimal("0.25"), new BigDecimal("0.15")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MarketThresholds(band, 20, new BigDecimal("0.2"), new BigDecimal("0.2")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MarketThresholds(band, 20, BigDecimal.ZERO, new BigDecimal("0.2")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MarketThresholds(band, 1, new BigDecimal("0.1"), new BigDecimal("0.2")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new MarketThresholds(band.negate(), 20, new BigDecimal("0.1"), new BigDecimal("0.2")))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
