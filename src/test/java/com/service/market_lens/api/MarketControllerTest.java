package com.service.market_lens.api;

import com.service.market_lens.analysis.MarketContextService;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.alphavantage.AlphaVantageFixtures;
import com.service.market_lens.metrics.IndexMetrics;
import com.service.market_lens.metrics.MarketContextEngine;
import com.service.market_lens.metrics.MarketThresholds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** Web layer only (@WebMvcTest): controller + ApiExceptionHandler, service mocked. */
@WebMvcTest(MarketController.class)
class MarketControllerTest {

    private static final String URL = "/api/v1/market/overview";

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    MarketContextService service;

    @Test
    void returnsLabeledIndices() {
        var thresholds = new MarketThresholds(new BigDecimal("0.01"), 20, new BigDecimal("0.15"), new BigDecimal("0.25"));
        IndexMetrics spy = MarketContextEngine.analyze(AlphaVantageFixtures.indexSnapshot("SPY"), "S&P 500 (SPY)", thresholds);
        when(service.overview()).thenReturn(MarketContextEngine.summarize(List.of(spy), List.of("QQQ")));

        assertThat(mvc.get().uri(URL))
                .hasStatusOk()
                .hasContentType(MediaType.APPLICATION_JSON)
                .bodyJson()
                .hasPathSatisfying("$.indices.length()", v -> v.assertThat().asNumber().isEqualTo(1))
                .hasPathSatisfying("$.indices[0].symbol", v -> v.assertThat().isEqualTo("SPY"))
                .hasPathSatisfying("$.indices[0].name", v -> v.assertThat().isEqualTo("S&P 500 (SPY)"))
                .hasPathSatisfying("$.indices[0].price", v -> v.assertThat().asNumber().isEqualTo(715.87))
                .hasPathSatisfying("$.indices[0].distanceFromTwoHundredDay",
                        v -> v.assertThat().asNumber().isEqualTo(-0.0196))
                .hasPathSatisfying("$.indices[0].volatility", v -> v.assertThat().asNumber().isEqualTo(0.2345))
                .hasPathSatisfying("$.indices[0].trend", v -> v.assertThat().isEqualTo("DOWNTREND"))
                .hasPathSatisfying("$.indices[0].volatilityLevel", v -> v.assertThat().isEqualTo("MODERATE"))
                .hasPathSatisfying("$.indices[0].asOf", v -> v.assertThat().isEqualTo("2026-11-19"))
                .hasPathSatisfying("$.unavailable[0]", v -> v.assertThat().isEqualTo("QQQ"))
                .hasPathSatisfying("$.overallTrend", v -> v.assertThat().isEqualTo("DOWNTREND"))
                .hasPathSatisfying("$.overallVolatility", v -> v.assertThat().isEqualTo("MODERATE"))
                .hasPathSatisfying("$.description", v -> v.assertThat().isEqualTo(
                        "The broad market is in a downtrend (1 of 1 index); volatility is moderate. No data for QQQ."))
                .hasPathSatisfying("$.asOf", v -> v.assertThat().isEqualTo("2026-11-19"))
                .hasPathSatisfying("$.disclaimer", v -> v.assertThat().asString().contains("Not financial advice"));
    }

    @Test
    void rateLimitIs503WithRetryAfter() {
        when(service.overview()).thenThrow(new ProviderRateLimitedException("test", Duration.ofMillis(1500)));

        assertThat(mvc.get().uri(URL))
                .hasStatus(503)
                .hasHeader("Retry-After", "2")
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void configurationErrorIsGeneric500() {
        when(service.overview()).thenThrow(new IllegalStateException("No configured index symbol is known: [SPY]"));

        assertThat(mvc.get().uri(URL))
                .hasStatus(500)
                .bodyJson()
                .hasPathSatisfying("$.detail", v -> v.assertThat().isEqualTo("An unexpected error occurred."));
    }
}
