package com.service.market_lens.analysis;

import com.service.market_lens.metrics.EarningsThresholds;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * Earnings comparison thresholds ({@code marketlens.earnings.*}, defaults in {@code scoring.yaml}), decimal fractions.
 * Bound here because the metrics feature has no Spring; exposed to it as {@link EarningsThresholds}.
 *
 * @param surpriseBand |surprise| at or below → INLINE; also the beat/miss line of the EPS surprise scoring rule
 * @param marginSwing  quarter-over-quarter net margin change that counts as notable
 * @param growthChange change in year-over-year revenue growth that counts as acceleration / deceleration
 */
@Validated
@ConfigurationProperties(prefix = "marketlens.earnings")
record EarningsProperties(
        @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal surpriseBand,
        @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal marginSwing,
        @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("1") BigDecimal growthChange) {

    EarningsThresholds toThresholds() {
        return new EarningsThresholds(surpriseBand, marginSwing, growthChange);
    }
}
