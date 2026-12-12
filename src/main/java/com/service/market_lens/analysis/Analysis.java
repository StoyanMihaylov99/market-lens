package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.metrics.MarketContext;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/**
 * Full analysis of one ticker: the deterministic part (metrics, earnings, score), the market context and the LLM's
 * narrative on top.
 *
 * @param market      {@code null} when no index could be fetched; the narrative then says so
 * @param generatedAt when the narrative was produced
 */
public record Analysis(
        FundamentalsAnalysis fundamentals,
        @Nullable MarketContext market,
        AnalysisNarrative narrative,
        Instant generatedAt) {

    public Analysis {
        Objects.requireNonNull(fundamentals, "fundamentals");
        Objects.requireNonNull(narrative, "narrative");
        Objects.requireNonNull(generatedAt, "generatedAt");
    }

    /**
     * Confidence of the whole analysis: the score's (rule coverage), lowered from {@code HIGH} to {@code MEDIUM} when
     * the market context is missing, because the narrative then judges the stock without the market backdrop
     * (decision D8). Never lowered to {@code LOW}: that means {@code INSUFFICIENT_DATA} (D7), which describes the
     * company's own data, not the market's.
     */
    public Confidence confidence() {
        Confidence base = fundamentals.score().confidence();
        return market == null && base == Confidence.HIGH ? Confidence.MEDIUM : base;
    }

    /**
     * {@code true} when every data source answered: earnings fetched and every configured index available. Only
     * complete analyses are cached, so a degraded one (an outage or rate limit at the time) is not served for the whole
     * cache TTL; the next request tries again.
     */
    public boolean complete() {
        return !fundamentals.earningsUnavailable() && market != null && market.unavailable().isEmpty();
    }
}
