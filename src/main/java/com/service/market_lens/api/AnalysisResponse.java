package com.service.market_lens.api;

import com.service.market_lens.analysis.Analysis;
import com.service.market_lens.analysis.AnalysisNarrative;
import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.RuleResult;
import com.service.market_lens.analysis.scoring.Score;
import com.service.market_lens.metrics.ComputedMetrics;
import com.service.market_lens.metrics.EarningsComparison;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.Trend;
import com.service.market_lens.metrics.VolatilityLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Body of {@code GET /api/v1/analysis/{ticker}}. Numbers, score, confidence and market labels come from code (the same
 * values as {@code /fundamentals} and {@code /market/overview}); the text fields come from the LLM.
 * Field descriptions are the {@link Schema} annotations (they appear in the OpenAPI document).
 */
public record AnalysisResponse(
        @Schema(example = "AAPL") String ticker,
        @Schema(description = "Final recommendation: the rule-based one, or one step away from it with a "
                + "`deviationReason`") Recommendation recommendation,
        @Schema(description = "The rule-based recommendation from the score") Recommendation baseRecommendation,
        @Schema(description = "Why `recommendation` differs from `baseRecommendation`; null when they are the same")
        @Nullable String deviationReason,
        @Schema(description = "From the share of rules that had data (code, not the model); at most `MEDIUM` without "
                + "market data. `LOW` always comes with `INSUFFICIENT_DATA`") Confidence confidence,
        @Schema(description = "0–100; null when no rule had data", minimum = "0", maximum = "100")
        @Nullable Integer score,
        @Schema(description = "Share of the scoring rules that had data, 0–1 (`0.5` = 3 of 6)") BigDecimal coverage,
        @Schema(description = "Computed metrics, as in `/fundamentals`") ComputedMetrics metrics,
        @Schema(description = "The two latest earnings releases compared, as in `/fundamentals`")
        EarningsComparison earnings,
        @Schema(description = "Every scoring rule's outcome, including skipped ones") List<RuleResult> rules,
        @Schema(description = "Computed market labels; null when no index data was available") @Nullable Market market,
        @Schema(description = "Written by the model") List<String> bullishFactors,
        @Schema(description = "Written by the model") List<String> bearishFactors,
        @Schema(description = "Written by the model") List<String> risks,
        @Schema(description = "The model's sentence about the market") String marketContext,
        @Schema(description = "Plain-language summary, written by the model") String summary,
        @Schema(description = "When the company data was fetched from the provider") Instant dataAsOf,
        @Schema(description = "When the narrative was written") Instant generatedAt,
        String disclaimer) {

    /** The market overview's labels without per-index details (those are on {@code /market/overview}). */
    @Schema(name = "AnalysisMarket")
    public record Market(@Nullable Trend overallTrend, @Nullable VolatilityLevel overallVolatility, String description,
                        List<String> unavailable, @Nullable LocalDate asOf) {
    }

    static AnalysisResponse from(Analysis analysis) {
        Score score = analysis.fundamentals().score();
        AnalysisNarrative narrative = analysis.narrative();
        MarketContext market = analysis.market();
        String reason = narrative.deviationReason() == null || narrative.deviationReason().isBlank()
                || narrative.recommendation() == score.recommendation() ? null : narrative.deviationReason();
        return new AnalysisResponse(
                analysis.fundamentals().ticker(),
                narrative.recommendation(),
                score.recommendation(),
                reason,
                analysis.confidence(),
                score.value(),
                score.coverage(),
                analysis.fundamentals().metrics(),
                analysis.fundamentals().earnings(),
                score.rules(),
                market == null ? null : new Market(market.overallTrend(), market.overallVolatility(),
                        market.description(), market.unavailable(), market.asOf()),
                narrative.bullishFactors(),
                narrative.bearishFactors(),
                narrative.risks(),
                narrative.marketContext(),
                narrative.summary(),
                analysis.fundamentals().dataAsOf(),
                analysis.generatedAt(),
                FundamentalsResponse.DISCLAIMER);
    }
}
