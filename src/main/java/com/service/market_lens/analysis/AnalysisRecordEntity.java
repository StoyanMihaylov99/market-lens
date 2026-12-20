package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Row of {@code analysis_record} (schema: {@code db/migration}). Written once, never updated. Stays inside the
 * package: everything else sees {@link AnalysisRecord}.
 */
@Entity(name = "AnalysisRecord")
@Table(name = "analysis_record")
class AnalysisRecordEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private @Nullable Long id;

    @Column(nullable = false, updatable = false, length = 12)
    private String ticker;

    @Enumerated(EnumType.STRING)
    @Column(name = "triggered_by", nullable = false, updatable = false, length = 16)
    private AnalysisTrigger trigger;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private Recommendation recommendation;

    @Enumerated(EnumType.STRING)
    @Column(name = "base_recommendation", nullable = false, updatable = false, length = 20)
    private Recommendation baseRecommendation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private Confidence confidence;

    @Column(updatable = false)
    private @Nullable Integer score;

    @Column(nullable = false, updatable = false)
    private BigDecimal coverage;

    @Column(nullable = false, updatable = false)
    private BigDecimal price;

    @Column(nullable = false, updatable = false)
    private boolean complete;

    @Column(nullable = false, updatable = false)
    private String summary;

    /** {@code metrics.ComputedMetrics} as JSON (jsonb). Not read back here; kept for backtesting (Phase 11). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private String metrics;

    @Column(name = "data_as_of", nullable = false, updatable = false)
    private Instant dataAsOf;

    @Column(name = "generated_at", nullable = false, updatable = false)
    private Instant generatedAt;

    /** For JPA only. */
    protected AnalysisRecordEntity() {
    }

    AnalysisRecordEntity(AnalysisRecord record, String metricsJson) {
        this.ticker = record.ticker();
        this.trigger = record.trigger();
        this.recommendation = record.recommendation();
        this.baseRecommendation = record.baseRecommendation();
        this.confidence = record.confidence();
        this.score = record.score();
        this.coverage = record.coverage();
        this.price = record.price();
        this.complete = record.complete();
        this.summary = record.summary();
        this.metrics = metricsJson;
        this.dataAsOf = record.dataAsOf();
        this.generatedAt = record.generatedAt();
    }

    AnalysisRecord toRecord() {
        return new AnalysisRecord(ticker, trigger, recommendation, baseRecommendation, confidence, score, coverage,
                price, complete, summary, dataAsOf, generatedAt);
    }

    Recommendation recommendation() {
        return recommendation;
    }
}
