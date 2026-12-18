package com.service.market_lens.api;

import com.service.market_lens.analysis.FundamentalsAnalysis;
import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.RuleResult;
import com.service.market_lens.analysis.scoring.Score;
import com.service.market_lens.metrics.ComputedMetrics;
import com.service.market_lens.metrics.EarningsComparison;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Body of {@code GET /api/v1/companies/{ticker}/fundamentals}: computed metrics, the latest-two-earnings comparison
 * and the rule-based score, no LLM. Field descriptions are the {@link Schema} annotations.
 */
public record FundamentalsResponse(
        @Schema(example = "AAPL") String ticker,
        @Schema(description = "Ratios, margins and growth as decimal fractions (4 places); money in the reporting "
                + "currency; flows are trailing twelve months. Null when inputs are missing or meaningless")
        ComputedMetrics metrics,
        @Schema(description = "The two latest earnings releases compared: quarter-over-quarter growth (seasonal, "
                + "not scored), EPS and revenue surprise, notable changes") EarningsComparison earnings,
        ScoreSummary score,
        @Schema(description = "Every scoring rule's outcome, including skipped ones") List<RuleResult> rules,
        @Schema(description = "When the company data was fetched from the provider") Instant dataAsOf,
        String disclaimer) {

    static final String DISCLAIMER =
            "For information only. Computed from third-party data that may be incomplete or delayed. Not financial advice.";

    /** The score without its rule list (which is returned as {@code rules}). */
    public record ScoreSummary(
            @Schema(description = "0–100; null when no rule had data", minimum = "0", maximum = "100")
            @Nullable Integer value,
            @Schema(description = "`INSUFFICIENT_DATA` exactly when confidence is `LOW`") Recommendation recommendation,
            @Schema(description = "From the share of rules that had data") Confidence confidence,
            @Schema(description = "Share of the scoring rules that had data, 0–1 (`0.5` = 3 of 6)")
            BigDecimal coverage) {
    }

    static FundamentalsResponse from(FundamentalsAnalysis analysis) {
        Score score = analysis.score();
        return new FundamentalsResponse(
                analysis.ticker(),
                analysis.metrics(),
                analysis.earnings(),
                new ScoreSummary(score.value(), score.recommendation(), score.confidence(), score.coverage()),
                score.rules(),
                analysis.dataAsOf(),
                DISCLAIMER);
    }
}
