package com.service.market_lens.api;

import com.service.market_lens.analysis.AnalysisRecord;
import com.service.market_lens.analysis.AnalysisTrigger;
import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Body of {@code GET /api/v1/analysis/{ticker}/history}: the stored analyses of one ticker, newest first. Field
 * descriptions are the {@link Schema} annotations (they appear in the OpenAPI document).
 */
public record AnalysisHistoryResponse(
        @Schema(example = "AAPL") String ticker,
        @Schema(description = "Newest first; empty when the ticker was never analysed") List<Entry> entries,
        String disclaimer) {

    /** One stored analysis: the headline values of the full analysis at that time. */
    @Schema(name = "AnalysisHistoryEntry")
    public record Entry(
            @Schema(description = "When the analysis was generated") Instant generatedAt,
            @Schema(description = "`ON_DEMAND` (a client request that was not served from the cache) or `SCHEDULED` "
                    + "(the watchlist schedule)") AnalysisTrigger trigger,
            @Schema(description = "Final recommendation, as `recommendation` in the analysis")
            Recommendation recommendation,
            @Schema(description = "The rule-based recommendation from the score") Recommendation baseRecommendation,
            Confidence confidence,
            @Schema(description = "0–100; null when no rule had data", minimum = "0", maximum = "100")
            @Nullable Integer score,
            @Schema(description = "Share of the scoring rules that had data, 0–1") BigDecimal coverage,
            @Schema(description = "Share price the metrics were computed with") BigDecimal price,
            @Schema(description = "`false` when earnings or an index were unavailable at the time") boolean complete,
            @Schema(description = "The model's summary at the time") String summary,
            @Schema(description = "When the company data was fetched from the provider") Instant dataAsOf) {
    }

    static AnalysisHistoryResponse from(String ticker, List<AnalysisRecord> records) {
        return new AnalysisHistoryResponse(ticker, records.stream()
                .map(r -> new Entry(r.generatedAt(), r.trigger(), r.recommendation(), r.baseRecommendation(),
                        r.confidence(), r.score(), r.coverage(), r.price(), r.complete(), r.summary(), r.dataAsOf()))
                .toList(), FundamentalsResponse.DISCLAIMER);
    }
}
