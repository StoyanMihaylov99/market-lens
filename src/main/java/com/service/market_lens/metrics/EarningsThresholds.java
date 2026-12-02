package com.service.market_lens.metrics;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Thresholds of the earnings comparison, all decimal fractions ({@code 0.02} = 2%, or 2 percentage points for
 * differences of fractions). Plain record so the metrics feature stays free of Spring; bound from configuration in
 * the analysis feature.
 *
 * @param surpriseBand  |surprise| ≤ band → {@link SurpriseOutcome#INLINE}; above → BEAT, below −band → MISS
 * @param marginSwing   net margin change (latest − previous quarter) that counts as notable
 * @param growthChange  change in year-over-year revenue growth (latest − previous quarter) that counts as
 *                      acceleration or deceleration
 */
public record EarningsThresholds(BigDecimal surpriseBand, BigDecimal marginSwing, BigDecimal growthChange) {

    public EarningsThresholds {
        requirePositive(surpriseBand, "surpriseBand");
        requirePositive(marginSwing, "marginSwing");
        requirePositive(growthChange, "growthChange");
    }

    private static void requirePositive(BigDecimal value, String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive, was " + value);
        }
    }
}
