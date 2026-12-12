package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.analysis.scoring.ScoringTestData;
import com.service.market_lens.metrics.ComputedMetricsBuilder;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import com.service.market_lens.metrics.EarningsComparator;
import com.service.market_lens.metrics.MetricsEngine;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PromptBuilderTest {

    private static final String SNAPSHOT = "/prompts/analysis-user-AAPL.txt";

    /**
     * The prompt for real AAPL data must not change by accident: a change in wording or number formatting changes
     * what the model sees. On a deliberate change, review target/analysis-user-AAPL.actual.txt and copy it over.
     */
    @Test
    void appleSnapshot() throws IOException {
        String actual = PromptBuilder.userPrompt(AnalysisTestData.apple(), AnalysisTestData.market());

        String expected;
        try (InputStream in = getClass().getResourceAsStream(SNAPSHOT)) {
            expected = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (!actual.equals(expected)) {
            Files.writeString(Path.of("target", "analysis-user-AAPL.actual.txt"), actual);
        }
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void missingMarketAndEarningsAreStated() {
        var thin = new FundamentalsAnalysis("XYZ", ComputedMetricsBuilder.complete().build(),
                EarningsComparator.compare(List.of(), ScoringTestData.EARNINGS),
                ScoringTestData.engine()
                        .score(ComputedMetricsBuilder.complete().build()),
                Instant.parse("2026-12-01T00:00:00Z"), false);

        String prompt = PromptBuilder.userPrompt(thin, null);

        assertThat(prompt).contains("No earnings data.", "Market data unavailable.");
    }

    @Test
    void insufficientDataTaskKeepsIt() {
        var empty = ComputedMetricsBuilder.metrics().build();
        var score = ScoringTestData.engine().score(empty);
        assertThat(score.recommendation()).isEqualTo(Recommendation.INSUFFICIENT_DATA);
        var analysis = new FundamentalsAnalysis("XYZ", empty,
                EarningsComparator.compare(List.of(), ScoringTestData.EARNINGS), score,
                Instant.parse("2026-12-01T00:00:00Z"), false);

        String prompt = PromptBuilder.userPrompt(analysis, AnalysisTestData.market());

        assertThat(prompt).contains("Score: n/a, recommendation INSUFFICIENT_DATA, confidence LOW (0 of 6 rules had data)",
                "The rule-based recommendation is INSUFFICIENT_DATA. Keep it", "- P/E: n/a");
    }

    @Test
    void notableChangesUseTheirOwnUnits() {
        // PLUG: net income turned positive (money) and a net margin swing (fraction) in the recorded data
        var plug = AlphaVantageFixtures.fundamentals("PLUG");
        var earnings = AlphaVantageFixtures.earnings("PLUG", FundamentalsService.EARNINGS_HISTORY);
        var metrics = MetricsEngine.compute(plug, earnings);
        var analysis = new FundamentalsAnalysis("PLUG", metrics, EarningsComparator.compare(earnings,
                ScoringTestData.EARNINGS), ScoringTestData.engine().score(metrics), plug.fetchedAt(), false);

        String prompt = PromptBuilder.userPrompt(analysis, null);

        assertThat(prompt).containsPattern("Notable: NET_INCOME_TURNED_(POSITIVE|NEGATIVE) from -?[\\d.]+ (million|billion) USD to")
                .doesNotContainPattern("NET_INCOME_TURNED_\\w+ from -?\\d+\\.\\d+%");
    }

    @Test
    void formatting() {
        assertThat(PromptBuilder.percent(new BigDecimal("0.27604"))).isEqualTo("27.60%");
        assertThat(PromptBuilder.signedPercent(new BigDecimal("0.0354"))).isEqualTo("+3.54%");
        assertThat(PromptBuilder.signedPercent(new BigDecimal("-0.0601"))).isEqualTo("-6.01%");
        assertThat(PromptBuilder.signedPercent(null)).isEqualTo("n/a");
        assertThat(PromptBuilder.number(new BigDecimal("38.6537"))).isEqualTo("38.65");
        assertThat(PromptBuilder.money(new BigDecimal("391035000000"), " USD")).isEqualTo("391.04 billion USD");
        assertThat(PromptBuilder.money(new BigDecimal("4030000000000"), " USD")).isEqualTo("4.03 trillion USD");
        assertThat(PromptBuilder.money(new BigDecimal("-12500000"), "")).isEqualTo("-12.50 million");
        assertThat(PromptBuilder.money(new BigDecimal("999.5"), " EUR")).isEqualTo("999.50 EUR");
    }
}
