package com.service.market_lens.analysis;

import com.service.market_lens.TestDatabase;
import com.service.market_lens.analysis.scoring.Recommendation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Recording and reading the history on the real schema (PostgreSQL container, Flyway, Hibernate validating the
 * mapping), with Boot's {@code JsonMapper} writing the metrics. Each test runs in a rolled-back transaction.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Import({TestDatabase.class, AnalysisHistory.class})
@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(OutputCaptureExtension.class)
class AnalysisHistoryIT {

    @Autowired
    AnalysisHistory history;

    @Autowired
    JdbcClient jdbc;

    /**
     * The container is shared: full-application tests that ran earlier (e.g. {@code CachingIT}) committed their
     * analyses. Deleted inside this test's transaction, so they come back on rollback.
     */
    @BeforeEach
    void startEmpty() {
        jdbc.sql("delete from analysis_record").update();
    }

    private static Analysis analysis(Recommendation chosen, String generatedAt) {
        return new Analysis(AnalysisTestData.apple(), AnalysisTestData.completeMarket(),
                AnalysisTestData.narrative(chosen, chosen == Recommendation.HOLD ? "" : "EPS beat"),
                Instant.parse(generatedAt));
    }

    @Test
    void recordsAreReadBackNewestFirstUpToTheLimit() {
        history.record(analysis(Recommendation.HOLD, "2026-12-16T22:30:00Z"), AnalysisTrigger.SCHEDULED);
        history.record(analysis(Recommendation.HOLD, "2026-12-18T09:00:00Z"), AnalysisTrigger.ON_DEMAND);
        history.record(analysis(Recommendation.BUY, "2026-12-17T22:30:00Z"), AnalysisTrigger.SCHEDULED);

        assertThat(history.recent("AAPL", 2)).extracting(AnalysisRecord::generatedAt, AnalysisRecord::trigger)
                .containsExactly(
                        tuple(Instant.parse("2026-12-18T09:00:00Z"), AnalysisTrigger.ON_DEMAND),
                        tuple(Instant.parse("2026-12-17T22:30:00Z"), AnalysisTrigger.SCHEDULED));
        assertThat(history.recent("MSFT", 10)).isEmpty();
    }

    @Test
    void aRecordReadsBackEqualToWhatWasStored() {
        Analysis analysis = analysis(Recommendation.BUY, "2026-12-18T09:00:00Z");

        history.record(analysis, AnalysisTrigger.ON_DEMAND);

        assertThat(history.recent("AAPL", 1)).singleElement()
                .usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .isEqualTo(AnalysisHistory.toRecord(analysis, AnalysisTrigger.ON_DEMAND));
    }

    @Test
    void theMetricsAreStoredAsJson() {
        Analysis analysis = analysis(Recommendation.HOLD, "2026-12-18T09:00:00Z");

        history.record(analysis, AnalysisTrigger.ON_DEMAND);

        Map<String, Object> row = jdbc.sql("""
                select metrics ->> 'ticker' as ticker, (metrics ->> 'priceToEarnings')::numeric as pe,
                       jsonb_typeof(metrics) as type
                from analysis_record""").query().singleRow();
        assertThat(row.get("type")).isEqualTo("object");
        assertThat(row.get("ticker")).isEqualTo("AAPL");
        assertThat((BigDecimal) row.get("pe")).isEqualByComparingTo(analysis.fundamentals().metrics().priceToEarnings());
    }

    @Test
    void aChangedRecommendationIsLogged(CapturedOutput output) {
        history.record(analysis(Recommendation.HOLD, "2026-12-17T22:30:00Z"), AnalysisTrigger.SCHEDULED);
        history.record(analysis(Recommendation.HOLD, "2026-12-18T09:00:00Z"), AnalysisTrigger.ON_DEMAND);
        assertThat(output).doesNotContain("Recommendation for AAPL changed");

        history.record(analysis(Recommendation.BUY, "2026-12-18T22:30:00Z"), AnalysisTrigger.SCHEDULED);

        assertThat(output).contains("Recommendation for AAPL changed: HOLD -> BUY (SCHEDULED)");
    }
}
