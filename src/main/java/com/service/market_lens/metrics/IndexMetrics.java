package com.service.market_lens.metrics;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Computed state of one market index (or its ETF proxy). Built by {@link MarketContextEngine#analyze}.
 * Prices in the instrument's currency; averages and fractions have 4 decimal places like every metric.
 *
 * @param symbol                    provider symbol, e.g. {@code SPY}
 * @param name                      display name from configuration, else the provider's; may be {@code null}
 * @param asOf                      trading day of {@code price}
 * @param price                     latest close
 * @param changePercent             change versus the previous close (fraction)
 * @param fiftyDayAverage           50-day simple moving average of the close
 * @param twoHundredDayAverage      200-day simple moving average of the close
 * @param distanceFromFiftyDay      (price − 50-day average) ÷ 50-day average (fraction); positive = above
 * @param distanceFromTwoHundredDay (price − 200-day average) ÷ 200-day average (fraction); positive = above
 * @param volatility                annualized sample standard deviation of the last N daily returns (fraction, √252
 *                                  scaling); {@code null} without N + 1 closes
 * @param trend                     from the two distances; {@code null} without any moving average
 * @param volatilityLevel           bucket of {@code volatility}; {@code null} when it is {@code null}
 */
public record IndexMetrics(
        String symbol,
        @Nullable String name,
        @Nullable LocalDate asOf,
        BigDecimal price,
        @Nullable BigDecimal changePercent,
        @Nullable BigDecimal fiftyDayAverage,
        @Nullable BigDecimal twoHundredDayAverage,
        @Nullable BigDecimal distanceFromFiftyDay,
        @Nullable BigDecimal distanceFromTwoHundredDay,
        @Nullable BigDecimal volatility,
        @Nullable Trend trend,
        @Nullable VolatilityLevel volatilityLevel) {

    public IndexMetrics {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(price, "price");
    }
}
