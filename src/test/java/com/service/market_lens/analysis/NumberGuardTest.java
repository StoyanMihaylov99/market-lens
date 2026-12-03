package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NumberGuardTest {

    private static final String PROMPT = "Net margin: 27.60%; P/E: 38.65; growth +11.72%; market cap 5.11 trillion USD; "
            + "S&P 500 (SPY): -1.96% vs 200-day average; revenue 1,234.5";

    private static AnalysisNarrative narrative(String summary, String... risks) {
        return new AnalysisNarrative(Recommendation.HOLD, "", List.of(), List.of(), List.of(risks), "Market text.",
                summary);
    }

    @Test
    void numbersCopiedFromTheDataPass() {
        var n = narrative("Margin 27.60%, P/E 38.65, growth 11.72%, cap 5.11 trillion, SPY 1.96% below its 200-day "
                + "average; revenue 1234.5.", "Valuation");
        assertThat(NumberGuard.check(n, PROMPT)).isEmpty();
    }

    @Test
    void inventedOrRoundedNumbersAreRejected() {
        var n = narrative("Growth is below 15.00% and margin about 27.6%.", "Debt above 1.5");
        assertThat(NumberGuard.check(n, PROMPT)).singleElement().asString()
                .contains("15.00", "27.6,", "1.5").doesNotContain("27.60");
    }

    @Test
    void smallCountsAreAllowed() {
        var n = narrative("Two of 6 rules, Q4, 10 points.", "Risk 1");
        assertThat(NumberGuard.check(n, PROMPT)).isEmpty();
    }

    @Test
    void checksEveryTextField() {
        var n = new AnalysisNarrative(Recommendation.BUY, "beat by 99%", List.of("42.42"), List.of("77.7"),
                List.of("risk"), "market 13.13", "ok");
        assertThat(NumberGuard.check(n, PROMPT)).singleElement().asString().contains("99", "42.42", "77.7", "13.13");
    }

    @Test
    void extractsNumbersWithoutSignPercentOrSeparators() {
        assertThat(NumberGuard.numbers("+11.72%, -1.96, 1,234.5 and 2026.")).containsExactly("11.72", "1.96", "1234.5",
                "2026");
    }
}
