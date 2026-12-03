package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.service.market_lens.analysis.scoring.Recommendation.HOLD;
import static com.service.market_lens.analysis.scoring.Recommendation.INSUFFICIENT_DATA;
import static org.assertj.core.api.Assertions.assertThat;

class RecommendationGuardTest {

    private static final String REASON = "EPS beat by 3.54% and growth accelerated";

    @ParameterizedTest(name = "{0} → {1} with reason")
    @CsvSource({"HOLD, HOLD", "HOLD, BUY", "HOLD, SELL", "BUY, BUY", "BUY, HOLD", "SELL, SELL", "SELL, HOLD",
            "INSUFFICIENT_DATA, INSUFFICIENT_DATA"})
    void allowedMovesWithReason(Recommendation base, Recommendation chosen) {
        assertThat(RecommendationGuard.check(base, AnalysisTestData.narrative(chosen, REASON))).isEmpty();
    }

    @ParameterizedTest(name = "keeping {0} needs no reason")
    @CsvSource({"BUY", "HOLD", "SELL", "INSUFFICIENT_DATA"})
    void keepingNeedsNoReason(Recommendation base) {
        assertThat(RecommendationGuard.check(base, AnalysisTestData.narrative(base, ""))).isEmpty();
    }

    @ParameterizedTest(name = "{0} → {1} is two steps")
    @CsvSource({"BUY, SELL", "SELL, BUY"})
    void twoStepsAreRejected(Recommendation base, Recommendation chosen) {
        assertThat(RecommendationGuard.check(base, AnalysisTestData.narrative(chosen, REASON)))
                .singleElement().asString().contains("at most one step", base.name());
    }

    @ParameterizedTest(name = "{0} → {1} without reason")
    @CsvSource({"HOLD, BUY", "HOLD, SELL", "BUY, HOLD", "SELL, HOLD"})
    void movingNeedsAReason(Recommendation base, Recommendation chosen) {
        assertThat(RecommendationGuard.check(base, AnalysisTestData.narrative(chosen, "  ")))
                .singleElement().asString().contains("deviationReason is required");
    }

    @ParameterizedTest(name = "INSUFFICIENT_DATA → {0}")
    @CsvSource({"BUY", "HOLD", "SELL"})
    void insufficientDataCannotBeLeft(Recommendation chosen) {
        assertThat(RecommendationGuard.check(INSUFFICIENT_DATA, AnalysisTestData.narrative(chosen, REASON)))
                .singleElement().asString().contains("must be INSUFFICIENT_DATA");
    }

    @ParameterizedTest(name = "{0} → INSUFFICIENT_DATA")
    @CsvSource({"BUY", "HOLD", "SELL"})
    void insufficientDataCannotBeProduced(Recommendation base) {
        assertThat(RecommendationGuard.check(base, AnalysisTestData.narrative(INSUFFICIENT_DATA, REASON)))
                .singleElement().asString().contains("reserved");
    }

    @Test
    void missingRecommendationIsLeftToBeanValidation() {
        assertThat(RecommendationGuard.check(HOLD, AnalysisTestData.narrative(null, ""))).isEmpty();
    }
}
