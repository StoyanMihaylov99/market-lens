package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Mapping and failure handling with the repository mocked; the database side is {@code AnalysisHistoryIT}. */
@ExtendWith(OutputCaptureExtension.class)
class AnalysisHistoryTest {

    private static final Instant GENERATED = Instant.parse("2026-12-18T22:31:00Z");

    private final AnalysisRecordRepository repository = mock(AnalysisRecordRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final AnalysisHistory history =
            new AnalysisHistory(repository, JsonMapper.builder().build(), transactions);

    private static Analysis analysis(Recommendation chosen) {
        return new Analysis(AnalysisTestData.apple(), null,
                AnalysisTestData.narrative(chosen, chosen == Recommendation.HOLD ? "" : "EPS beat"), GENERATED);
    }

    @Test
    void recordHoldsTheHeadlineValuesOfTheAnalysis() {
        Analysis analysis = analysis(Recommendation.BUY);

        AnalysisRecord record = AnalysisHistory.toRecord(analysis, AnalysisTrigger.SCHEDULED);

        assertThat(record.ticker()).isEqualTo("AAPL");
        assertThat(record.trigger()).isEqualTo(AnalysisTrigger.SCHEDULED);
        assertThat(record.recommendation()).isEqualTo(Recommendation.BUY);
        assertThat(record.baseRecommendation()).isEqualTo(Recommendation.HOLD);
        assertThat(record.confidence()).as("the analysis' (no market: HIGH -> MEDIUM)").isEqualTo(Confidence.MEDIUM);
        assertThat(record.score()).isEqualTo(63);
        assertThat(record.coverage()).isEqualByComparingTo("1");
        assertThat(record.price()).isEqualTo(analysis.fundamentals().metrics().price());
        assertThat(record.complete()).isFalse();
        assertThat(record.summary()).isEqualTo(analysis.narrative().summary());
        assertThat(record.dataAsOf()).isEqualTo(analysis.fundamentals().dataAsOf());
        assertThat(record.generatedAt()).isEqualTo(GENERATED);
    }

    @Test
    void anUnavailableDatabaseDoesNotFailTheAnalysisAndIsTriedOnce(CapturedOutput output) {
        when(transactions.getTransaction(any()))
                .thenThrow(new CannotCreateTransactionException("Could not open JPA EntityManager"));

        assertThatCode(() -> history.record(analysis(Recommendation.HOLD), AnalysisTrigger.ON_DEMAND))
                .doesNotThrowAnyException();
        assertThat(output).contains("Analysis of AAPL not recorded in the history: Could not open JPA EntityManager");
        verifyNoInteractions(repository); // the one failed connection attempt is all the caller waits for
    }

    @Test
    void aFailedLookupDoesNotFailTheAnalysis() {
        when(repository.findFirstByTickerOrderByGeneratedAtDescIdDesc(anyString()))
                .thenThrow(new DataAccessResourceFailureException("connection lost"));

        assertThatCode(() -> history.record(analysis(Recommendation.HOLD), AnalysisTrigger.ON_DEMAND))
                .doesNotThrowAnyException();
        verify(repository, never()).save(any());
    }

    @Test
    void aFailedSaveDoesNotFailTheAnalysis() {
        when(repository.save(any())).thenThrow(new DataAccessResourceFailureException("connection lost"));

        assertThatCode(() -> history.record(analysis(Recommendation.HOLD), AnalysisTrigger.ON_DEMAND))
                .doesNotThrowAnyException();
    }

    @Test
    void anUnexpectedFailureDoesNotFailTheAnalysisAndIsLoggedWithItsStackTrace(CapturedOutput output) {
        when(repository.save(any())).thenThrow(new IllegalStateException("bug"));

        assertThatCode(() -> history.record(analysis(Recommendation.HOLD), AnalysisTrigger.ON_DEMAND))
                .doesNotThrowAnyException();
        assertThat(output).contains("ERROR").contains("Analysis of AAPL not recorded in the history")
                .contains("java.lang.IllegalStateException: bug");
    }

    @Test
    void metricsThatCannotBeWrittenDoNotFailTheAnalysis(CapturedOutput output) {
        JsonMapper failing = mock(JsonMapper.class);
        when(failing.writeValueAsString(any())).thenThrow(DatabindException.from((JsonGenerator) null, "no"));
        AnalysisHistory history = new AnalysisHistory(repository, failing, transactions);

        assertThatCode(() -> history.record(analysis(Recommendation.HOLD), AnalysisTrigger.ON_DEMAND))
                .doesNotThrowAnyException();
        assertThat(output).contains("Analysis of AAPL not recorded in the history");
        verifyNoInteractions(repository, transactions);
    }

    @Test
    void limitMustBeWithinRange() {
        assertThatThrownBy(() -> history.recent("AAPL", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> history.recent("AAPL", AnalysisHistory.MAX_LIMIT + 1))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).findByTickerOrderByGeneratedAtDescIdDesc(anyString(), any(Limit.class));
    }
}
