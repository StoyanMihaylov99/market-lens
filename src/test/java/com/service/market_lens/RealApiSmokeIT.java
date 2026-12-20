package com.service.market_lens;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Against the real Alpha Vantage API (and the real LLM when a key is given): catches vendor API drift that the recorded
 * fixtures can't, e.g. a renamed field that maps to {@code null}. Runs only with {@code -Psmoke} (smoke.yml, weekly or
 * by hand), never in PR CI, and only when {@code MARKET_DATA_API_KEY} is set.
 * <p>
 * Cost per run: 9 Alpha Vantage requests (7 for the company, 2 for one index) of the free tier's 25 a day, about two
 * minutes at 12 s spacing; with {@code LLM_API_KEY} also one to three LLM calls. Exactly one of the two tests runs, so
 * the requests are not spent twice. No Redis: every request reaches the provider.
 */
@SpringBootTest(properties = {
        "marketlens.market-context.indices[0].symbol=SPY",
        "marketlens.market-context.indices[0].name=S&P 500 (SPY)",
        "spring.cache.type=none"})
@Import(TestDatabase.class)
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "MARKET_DATA_API_KEY", matches = ".+")
class RealApiSmokeIT {

    /** Alpha Vantage's own documentation ticker: long history, every statement present. */
    private static final String TICKER = "IBM";

    @Autowired
    MockMvcTester mvc;

    @Test
    @DisabledIfEnvironmentVariable(named = "LLM_API_KEY", matches = ".+")
    void fundamentalsAndMarketOverviewMapCompletely() {
        assertThat(mvc.get().uri("/api/v1/companies/{ticker}/fundamentals", TICKER))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.metrics.price", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.metrics.revenueTtm", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.metrics.debtToEquity", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.metrics.freeCashFlowTtm", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.earnings.latest.epsActual", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.score.confidence", v -> v.assertThat().isEqualTo("HIGH"));

        assertThat(mvc.get().uri("/api/v1/market/overview"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.unavailable", v -> v.assertThat().asArray().isEmpty())
                .hasPathSatisfying("$.indices[0].twoHundredDayAverage", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.indices[0].trend", v -> v.assertThat().isNotNull());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LLM_API_KEY", matches = ".+")
    void fullAnalysisWithTheRealModel() {
        assertThat(mvc.get().uri("/api/v1/analysis/{ticker}", TICKER))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.metrics.revenueTtm", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.earnings.latest.epsActual", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.market.overallTrend", v -> v.assertThat().isNotNull())
                .hasPathSatisfying("$.confidence", v -> v.assertThat().isEqualTo("HIGH"))
                .hasPathSatisfying("$.summary", v -> v.assertThat().asString().isNotBlank());
    }
}
