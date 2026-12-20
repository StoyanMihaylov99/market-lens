package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One stored analysis: what was recommended for a ticker at one point in time. A read-only view of the history
 * ({@link AnalysisHistory}); the narrative's other text and the per-rule details are not kept.
 *
 * @param recommendation     the final one (the model may have moved it one step from {@code baseRecommendation})
 * @param confidence         of the whole analysis ({@link Analysis#confidence()})
 * @param score              0–100; {@code null} when no scoring rule had data
 * @param coverage           share of scoring rules that had data, 0–1
 * @param price              the share price the metrics were computed with
 * @param complete           {@code true} when earnings and every index were available ({@link Analysis#complete()})
 * @param summary            the model's summary
 */
public record AnalysisRecord(
        String ticker,
        AnalysisTrigger trigger,
        Recommendation recommendation,
        Recommendation baseRecommendation,
        Confidence confidence,
        @Nullable Integer score,
        BigDecimal coverage,
        BigDecimal price,
        boolean complete,
        String summary,
        Instant dataAsOf,
        Instant generatedAt) {

    public AnalysisRecord {
        Objects.requireNonNull(ticker, "ticker");
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(recommendation, "recommendation");
        Objects.requireNonNull(baseRecommendation, "baseRecommendation");
        Objects.requireNonNull(confidence, "confidence");
        Objects.requireNonNull(coverage, "coverage");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(dataAsOf, "dataAsOf");
        Objects.requireNonNull(generatedAt, "generatedAt");
    }
}
