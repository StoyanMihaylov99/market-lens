package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.ScoringTestData;
import com.service.market_lens.metrics.ComputedMetricsBuilder;
import com.service.market_lens.metrics.EarningsComparator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Derived properties of an {@link Analysis}: effective confidence (D8) and completeness (what may be cached). */
class AnalysisTest {

    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
    private static final AnalysisNarrative NARRATIVE = AnalysisTestData.narrative(Recommendation.HOLD, "");

    private static FundamentalsAnalysis withEarningsUnavailable(FundamentalsAnalysis f) {
        return new FundamentalsAnalysis(f.ticker(), f.metrics(), f.earnings(), f.score(), f.dataAsOf(), true);
    }

    @Test
    void confidenceIsTheScoresWhenTheMarketIsKnown() {
        var analysis = new Analysis(AnalysisTestData.apple(), AnalysisTestData.completeMarket(), NARRATIVE, NOW);

        assertThat(analysis.confidence()).isEqualTo(Confidence.HIGH);
    }

    @Test
    void highConfidenceDropsToMediumWithoutMarket() {
        var analysis = new Analysis(AnalysisTestData.apple(), null, NARRATIVE, NOW);

        assertThat(analysis.confidence()).isEqualTo(Confidence.MEDIUM);
    }

    @Test
    void lowConfidenceIsNeverChanged() {
        var empty = ComputedMetricsBuilder.metrics().build();
        var thin = new FundamentalsAnalysis("XYZ", empty, EarningsComparator.compare(List.of(), ScoringTestData.EARNINGS),
                ScoringTestData.engine().score(empty), NOW, false);
        var analysis = new Analysis(thin, null, AnalysisTestData.narrative(Recommendation.INSUFFICIENT_DATA, ""), NOW);

        assertThat(thin.score().confidence()).isEqualTo(Confidence.LOW);
        assertThat(analysis.confidence()).as("LOW stays LOW (INSUFFICIENT_DATA, D7)").isEqualTo(Confidence.LOW);
    }

    @Test
    void completeWhenEveryDataSourceAnswered() {
        assertThat(new Analysis(AnalysisTestData.apple(), AnalysisTestData.completeMarket(), NARRATIVE, NOW).complete())
                .isTrue();
    }

    @Test
    void incompleteWithoutMarket() {
        assertThat(new Analysis(AnalysisTestData.apple(), null, NARRATIVE, NOW).complete()).isFalse();
    }

    @Test
    void incompleteWithAnUnavailableIndex() {
        // AnalysisTestData.market() lists QQQ as unavailable
        assertThat(new Analysis(AnalysisTestData.apple(), AnalysisTestData.market(), NARRATIVE, NOW).complete())
                .isFalse();
    }

    @Test
    void incompleteWhenEarningsCouldNotBeFetched() {
        var analysis = new Analysis(withEarningsUnavailable(AnalysisTestData.apple()), AnalysisTestData.completeMarket(),
                NARRATIVE, NOW);

        assertThat(analysis.complete()).isFalse();
    }
}
