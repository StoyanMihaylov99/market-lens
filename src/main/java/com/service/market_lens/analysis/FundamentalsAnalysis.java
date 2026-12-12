package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Score;
import com.service.market_lens.metrics.ComputedMetrics;
import com.service.market_lens.metrics.EarningsComparison;

import java.time.Instant;
import java.util.Objects;

/**
 * Deterministic view of one company: computed metrics, the latest-two-earnings comparison and the rule-based score.
 * No LLM involved.
 *
 * @param dataAsOf            when the underlying market data was fetched from the provider
 * @param earningsUnavailable {@code true} when fetching the earnings failed (outage, rate limit) and the analysis went
 *                            on without them; {@code false} when they were fetched, even if the company has none yet.
 *                            A degraded analysis is not cached, so the next request tries the earnings again.
 */
public record FundamentalsAnalysis(String ticker, ComputedMetrics metrics, EarningsComparison earnings, Score score,
                                   Instant dataAsOf, boolean earningsUnavailable) {

    public FundamentalsAnalysis {
        Objects.requireNonNull(ticker, "ticker");
        Objects.requireNonNull(metrics, "metrics");
        Objects.requireNonNull(earnings, "earnings");
        Objects.requireNonNull(score, "score");
        Objects.requireNonNull(dataAsOf, "dataAsOf");
    }
}
