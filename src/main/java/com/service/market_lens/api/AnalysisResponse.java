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
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Body of {@code GET /api/v1/analysis/{ticker}}. Numbers, score, confidence and market labels come from code (the same
 * values as {@code /fundamentals} and {@code /market/overview}); the text fields come from the LLM.
 *
 * @param recommendation     final recommendation: the rule-based one, or one step away from it with a reason
 * @param baseRecommendation the rule-based recommendation
 * @param deviationReason    why the two differ; {@code null} when they don't
 * @param confidence         from scoring coverage (code), not from the LLM; capped at MEDIUM without market data
 * @param score              0–100, {@code null} when no rule could run
 * @param market             computed market labels; {@code null} when no index data was available
 * @param marketContext      the LLM's sentence about the market
 * @param dataAsOf           when the market data was fetched
 * @param generatedAt        when the narrative was written
 */
public record AnalysisResponse(
        String ticker,
        Recommendation recommendation,
        Recommendation baseRecommendation,
        @Nullable String deviationReason,
        Confidence confidence,
        @Nullable Integer score,
        BigDecimal coverage,
        ComputedMetrics metrics,
        EarningsComparison earnings,
        List<RuleResult> rules,
        @Nullable Market market,
        List<String> bullishFactors,
        List<String> bearishFactors,
        List<String> risks,
        String marketContext,
        String summary,
        Instant dataAsOf,
        Instant generatedAt,
        String disclaimer) {

    /** The market overview's labels without per-index details (those are on {@code /market/overview}). */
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
