package com.service.market_lens.analysis;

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
}
