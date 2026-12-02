package com.service.market_lens.analysis.scoring;

import com.service.market_lens.metrics.ComputedMetrics;

import java.math.BigDecimal;

import static com.service.market_lens.analysis.scoring.ScoringRule.percent;

/**
 * Higher year-over-year revenue growth scores higher; shrinking revenue earns nothing. YoY rather than QoQ, so a
 * seasonal company is not penalised every year after its strongest quarter (decided 2026-12-02).
 */
final class GrowthRule implements ScoringRule {

    static final String NAME = "growth";

    private final ScoringProperties.Growth config;

    GrowthRule(ScoringProperties.Growth config) {
        this.config = config;
    }

    @Override
    public RuleResult evaluate(ComputedMetrics metrics) {
        int max = config.maxPoints();
        BigDecimal growth = metrics.revenueGrowthYoY();
        if (growth == null) {
            return RuleResult.skipped(NAME, max, "Year-over-year revenue growth unavailable");
        }
        String value = "Revenue growth YoY " + percent(growth);
        if (growth.compareTo(config.strong()) >= 0) {
            return RuleResult.applied(NAME, Tier.STRONG, max, value + " is at or above " + percent(config.strong()));
        }
        if (growth.compareTo(config.moderate()) >= 0) {
            return RuleResult.applied(NAME, Tier.GOOD, max, value + " is at or above " + percent(config.moderate()));
        }
        if (growth.signum() >= 0) {
            return RuleResult.applied(NAME, Tier.WEAK, max, value + " is below " + percent(config.moderate()));
        }
        return RuleResult.applied(NAME, Tier.POOR, max, value + ": revenue is shrinking");
    }
}
