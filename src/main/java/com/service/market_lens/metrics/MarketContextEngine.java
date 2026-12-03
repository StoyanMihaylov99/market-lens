package com.service.market_lens.metrics;

import com.service.market_lens.marketdata.DailyClose;
import com.service.market_lens.marketdata.IndexSnapshot;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static com.service.market_lens.metrics.MetricsMath.CONTEXT;
import static com.service.market_lens.metrics.MetricsMath.ROUNDING;
import static com.service.market_lens.metrics.MetricsMath.SCALE;
import static com.service.market_lens.metrics.MetricsMath.divideByPositive;
import static com.service.market_lens.metrics.MetricsMath.subtract;

/**
 * Trend and volatility labels for market indices, and their aggregation into a {@link MarketContext}.
 * Pure and stateless like {@link MetricsEngine}: no Spring, no I/O, no clock.
 * <ul>
 *   <li><b>Trend</b> per index: the price's distance from its 50- and 200-day moving averages. Above every available
 *       average by more than the band → {@link Trend#UPTREND}; below every one by more than the band →
 *       {@link Trend#DOWNTREND}; otherwise {@link Trend#SIDEWAYS}.</li>
 *   <li><b>Volatility</b> per index: sample standard deviation of the last N simple daily returns, annualized with
 *       √252 (trading days per year), bucketed into {@link VolatilityLevel}s.</li>
 *   <li><b>Overall</b>: majority vote for the trend, median for the volatility (see {@link MarketContext}).</li>
 * </ul>
 */
public final class MarketContextEngine {

    static final BigDecimal TRADING_DAYS_PER_YEAR = BigDecimal.valueOf(252);

    private MarketContextEngine() {
    }

    /**
     * @param snapshot    provider data, history newest first
     * @param displayName name to show; {@code null} keeps the provider's name
     */
    public static IndexMetrics analyze(IndexSnapshot snapshot, @Nullable String displayName, MarketThresholds thresholds) {
        BigDecimal price = snapshot.price();
        BigDecimal fiftyDay = round(snapshot.fiftyDayAverage());
        BigDecimal twoHundredDay = round(snapshot.twoHundredDayAverage());
        BigDecimal fromFifty = divideByPositive(subtract(price, fiftyDay), fiftyDay);
        BigDecimal fromTwoHundred = divideByPositive(subtract(price, twoHundredDay), twoHundredDay);
        BigDecimal volatility = annualizedVolatility(snapshot.history(), thresholds.volatilityWindow());
        return new IndexMetrics(
                snapshot.symbol(),
                displayName != null ? displayName : snapshot.name(),
                snapshot.history().isEmpty() ? null : snapshot.history().getFirst().date(),
                price,
                round(snapshot.changePercent()),
                fiftyDay,
                twoHundredDay,
                fromFifty,
                fromTwoHundred,
                volatility,
                trend(fromFifty, fromTwoHundred, thresholds.trendBand()),
                volatilityLevel(volatility, thresholds));
    }

    /**
     * @param indices     indices that had data, in display order
     * @param unavailable symbols of the indices that did not
     */
    public static MarketContext summarize(List<IndexMetrics> indices, List<String> unavailable) {
        Trend overallTrend = overallTrend(indices);
        VolatilityLevel overallVolatility = overallVolatility(indices);
        LocalDate asOf = indices.stream().map(IndexMetrics::asOf).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        return new MarketContext(indices, unavailable, overallTrend, overallVolatility,
                describe(indices, unavailable, overallTrend, overallVolatility), asOf);
    }

    // ------------------------------------------------------------------ per index

    /**
     * Annualized sample standard deviation of the newest {@code window} simple daily returns, 4 decimal places.
     * {@code null} with fewer than {@code window + 1} closes or a non-positive close (a return would be undefined).
     */
    static @Nullable BigDecimal annualizedVolatility(List<DailyClose> history, int window) {
        if (window < 2 || history.size() < window + 1) {
            return null;
        }
        List<BigDecimal> returns = new ArrayList<>(window);
        for (int i = 0; i < window; i++) {
            BigDecimal today = history.get(i).close();
            BigDecimal yesterday = history.get(i + 1).close();
            if (today.signum() <= 0 || yesterday.signum() <= 0) {
                return null;
            }
            returns.add(today.divide(yesterday, CONTEXT).subtract(BigDecimal.ONE));
        }
        BigDecimal n = BigDecimal.valueOf(window);
        BigDecimal mean = returns.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(n, CONTEXT);
        BigDecimal sumOfSquares = returns.stream()
                .map(r -> r.subtract(mean).pow(2, CONTEXT))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal variance = sumOfSquares.divide(n.subtract(BigDecimal.ONE), CONTEXT);
        return variance.multiply(TRADING_DAYS_PER_YEAR, CONTEXT).sqrt(CONTEXT).setScale(SCALE, ROUNDING);
    }

    /**
     * @param fromFifty      price's distance from the 50-day average (fraction); {@code null} if unknown
     * @param fromTwoHundred price's distance from the 200-day average (fraction); {@code null} if unknown
     * @return {@code null} when neither distance is known
     */
    static @Nullable Trend trend(@Nullable BigDecimal fromFifty, @Nullable BigDecimal fromTwoHundred, BigDecimal band) {
        List<BigDecimal> distances = new ArrayList<>(2);
        if (fromFifty != null) {
            distances.add(fromFifty);
        }
        if (fromTwoHundred != null) {
            distances.add(fromTwoHundred);
        }
        if (distances.isEmpty()) {
            return null;
        }
        if (distances.stream().allMatch(d -> d.compareTo(band) > 0)) {
            return Trend.UPTREND;
        }
        if (distances.stream().allMatch(d -> d.compareTo(band.negate()) < 0)) {
            return Trend.DOWNTREND;
        }
        return Trend.SIDEWAYS;
    }

    static @Nullable VolatilityLevel volatilityLevel(@Nullable BigDecimal volatility, MarketThresholds thresholds) {
        if (volatility == null) {
            return null;
        }
        if (volatility.compareTo(thresholds.lowVolatility()) < 0) {
            return VolatilityLevel.LOW;
        }
        return volatility.compareTo(thresholds.highVolatility()) < 0 ? VolatilityLevel.MODERATE : VolatilityLevel.HIGH;
    }

    // ------------------------------------------------------------------ aggregate

    private static @Nullable Trend overallTrend(List<IndexMetrics> indices) {
        Map<Trend, Long> votes = trendVotes(indices);
        long classified = votes.values().stream().mapToLong(Long::longValue).sum();
        if (classified == 0) {
            return null;
        }
        return votes.entrySet().stream()
                .filter(e -> e.getValue() * 2 > classified)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(Trend.SIDEWAYS);
    }

    private static @Nullable VolatilityLevel overallVolatility(List<IndexMetrics> indices) {
        List<VolatilityLevel> levels = indices.stream().map(IndexMetrics::volatilityLevel).filter(Objects::nonNull)
                .sorted().toList();
        return levels.isEmpty() ? null : levels.get(levels.size() / 2); // upper median on a tie
    }

    private static Map<Trend, Long> trendVotes(List<IndexMetrics> indices) {
        Map<Trend, Long> votes = new EnumMap<>(Trend.class);
        indices.stream().map(IndexMetrics::trend).filter(Objects::nonNull)
                .forEach(t -> votes.merge(t, 1L, Long::sum));
        return votes;
    }

    /**
     * E.g. "The broad market is in an uptrend (2 of 3 indices); volatility is moderate." No numbers, so the sentence
     * needs no locale-specific formatting.
     */
    static String describe(List<IndexMetrics> indices, List<String> unavailable,
                           @Nullable Trend overallTrend, @Nullable VolatilityLevel overallVolatility) {
        StringBuilder text = new StringBuilder();
        if (indices.isEmpty()) {
            text.append("No index data available.");
        } else {
            Map<Trend, Long> votes = trendVotes(indices);
            long classified = votes.values().stream().mapToLong(Long::longValue).sum();
            if (overallTrend == null) {
                text.append("The broad market trend is unknown (not enough price history)");
            } else if (votes.getOrDefault(overallTrend, 0L) * 2 > classified) {
                text.append("The broad market ").append(phrase(overallTrend)).append(" (")
                        .append(votes.get(overallTrend)).append(" of ").append(classified)
                        .append(classified == 1 ? " index)" : " indices)");
            } else {
                text.append("The broad market shows mixed trends (")
                        .append(votes.getOrDefault(Trend.UPTREND, 0L)).append(" up, ")
                        .append(votes.getOrDefault(Trend.DOWNTREND, 0L)).append(" down, ")
                        .append(votes.getOrDefault(Trend.SIDEWAYS, 0L)).append(" sideways)");
            }
            text.append("; volatility is ")
                    .append(overallVolatility == null ? "unknown" : overallVolatility.name().toLowerCase(Locale.ROOT))
                    .append('.');
        }
        if (!unavailable.isEmpty()) {
            text.append(" No data for ").append(String.join(", ", unavailable)).append('.');
        }
        return text.toString();
    }

    private static String phrase(Trend trend) {
        return switch (trend) {
            case UPTREND -> "is in an uptrend";
            case DOWNTREND -> "is in a downtrend";
            case SIDEWAYS -> "is moving sideways";
        };
    }

    private static @Nullable BigDecimal round(@Nullable BigDecimal value) {
        return value == null ? null : value.setScale(SCALE, ROUNDING);
    }
}
