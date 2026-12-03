package com.service.market_lens.api;

import com.service.market_lens.metrics.IndexMetrics;
import com.service.market_lens.metrics.MarketContext;
import com.service.market_lens.metrics.Trend;
import com.service.market_lens.metrics.VolatilityLevel;
import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.util.List;

/**
 * Body of {@code GET /api/v1/market/overview}: deterministic labels for the broad market, no LLM.
 *
 * @param indices     per-index prices, moving averages, distances, volatility and labels
 * @param unavailable configured index symbols that could not be fetched this time
 * @param asOf        newest trading day in the data
 */
public record MarketOverviewResponse(
        List<IndexMetrics> indices,
        List<String> unavailable,
        @Nullable Trend overallTrend,
        @Nullable VolatilityLevel overallVolatility,
        String description,
        @Nullable LocalDate asOf,
        String disclaimer) {

    static MarketOverviewResponse from(MarketContext context) {
        return new MarketOverviewResponse(context.indices(), context.unavailable(), context.overallTrend(),
                context.overallVolatility(), context.description(), context.asOf(), FundamentalsResponse.DISCLAIMER);
    }
}
