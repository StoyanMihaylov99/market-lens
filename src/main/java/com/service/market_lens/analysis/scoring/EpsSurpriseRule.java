package com.service.market_lens.analysis.scoring;

import com.service.market_lens.metrics.ComputedMetrics;

import java.math.BigDecimal;

import static com.service.market_lens.analysis.scoring.ScoringRule.percent;

/**
 * Beating the EPS estimate scores higher: strong beat → strong, beat → good, inline (within ± the band) → weak,
 * miss → poor. The inline band is the earnings comparison's ({@code marketlens.earnings.surprise-band}), so "beat"
 * means the same in the rule and in the response's earnings block.
 */
final class EpsSurpriseRule implements ScoringRule {

    static final String NAME = "eps-surprise";

    private final ScoringProperties.EpsSurprise config;
    private final BigDecimal inlineBand;

    /** @throws IllegalArgumentException if strong-beat is not above the inline band (stops the app at startup) */
    EpsSurpriseRule(ScoringProperties.EpsSurprise config, BigDecimal inlineBand) {
        if (config.strongBeat().compareTo(inlineBand) <= 0) {
            throw new IllegalArgumentException("marketlens.scoring.eps-surprise.strong-beat (" + config.strongBeat()
                    + ") must be above marketlens.earnings.surprise-band (" + inlineBand + ")");
        }
        this.config = config;
        this.inlineBand = inlineBand;
    }

    @Override
    public RuleResult evaluate(ComputedMetrics metrics) {
        int max = config.maxPoints();
        BigDecimal surprise = metrics.epsSurprise();
        if (surprise == null) {
            return RuleResult.skipped(NAME, max, "EPS surprise unavailable (no earnings data or estimate)");
        }
        String value = "EPS surprise " + percent(surprise);
        if (surprise.compareTo(config.strongBeat()) >= 0) {
            return RuleResult.applied(NAME, Tier.STRONG, max, value + " is a strong beat (at or above "
                    + percent(config.strongBeat()) + ")");
        }
        if (surprise.compareTo(inlineBand) > 0) {
            return RuleResult.applied(NAME, Tier.GOOD, max, value + " is a beat (above " + percent(inlineBand) + ")");
        }
        if (surprise.compareTo(inlineBand.negate()) >= 0) {
            return RuleResult.applied(NAME, Tier.WEAK, max, value + " is in line (within ±" + percent(inlineBand) + ")");
        }
        return RuleResult.applied(NAME, Tier.POOR, max, value + " is a miss (below −" + percent(inlineBand) + ")");
    }
}
