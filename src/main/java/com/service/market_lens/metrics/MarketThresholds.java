package com.service.market_lens.metrics;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Labeling thresholds for the market context. Decimal fractions, like every threshold in the project.
 *
 * @param trendBand        how far (fraction of the average) the price must be above or below a moving average to
 *                         count as above or below it; closer than that is "at" the average, so the trend is
 *                         {@link Trend#SIDEWAYS} instead of flipping on noise
 * @param volatilityWindow number of daily returns in the volatility calculation (needs one more close than that)
 * @param lowVolatility    annualized volatility below this → {@link VolatilityLevel#LOW}
 * @param highVolatility   annualized volatility at or above this → {@link VolatilityLevel#HIGH}; in between → MODERATE
 */
public record MarketThresholds(BigDecimal trendBand, int volatilityWindow, BigDecimal lowVolatility,
                               BigDecimal highVolatility) {

    public MarketThresholds {
        Objects.requireNonNull(trendBand, "trendBand");
        Objects.requireNonNull(lowVolatility, "lowVolatility");
        Objects.requireNonNull(highVolatility, "highVolatility");
        if (trendBand.signum() < 0) {
            throw new IllegalArgumentException("trendBand must not be negative: " + trendBand);
        }
        if (volatilityWindow < 2) {
            throw new IllegalArgumentException("volatilityWindow needs at least 2 returns: " + volatilityWindow);
        }
        if (lowVolatility.signum() <= 0 || highVolatility.compareTo(lowVolatility) <= 0) {
            throw new IllegalArgumentException(
                    "volatility thresholds must satisfy 0 < low < high: " + lowVolatility + ", " + highVolatility);
        }
    }
}
