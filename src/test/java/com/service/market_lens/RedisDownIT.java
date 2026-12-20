package com.service.market_lens;

import com.service.market_lens.ai.StructuredOutputClient;
import com.service.market_lens.analysis.AnalysisNarrative;
import com.service.market_lens.analysis.AnalysisTestData;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.VendorAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Redis is down (nothing listens on the configured port): requests still succeed, just uncached. The cache error
 * handler logs and lets the method run. (Docker is still needed, for the database: {@link TestDatabase}.)
 */
@SpringBootTest(properties = {
        "marketlens.market-data.provider=stub",
        "marketlens.market-context.indices[0].symbol=SPY",
        "marketlens.market-context.indices[0].name=S&P 500 (SPY)",
        "spring.data.redis.port=1"})   // nothing listens there: connection refused at once
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureMockMvc
@Import({StubMarketData.class, TestDatabase.class})
class RedisDownIT {

    @Autowired
    MockMvcTester mvc;

    @Autowired
    @VendorAdapter
    MarketDataProvider vendor;

    @MockitoBean
    StructuredOutputClient llm;

    @BeforeEach
    void stub() {
        StubMarketData.answerFromFixtures(vendor);
        when(llm.generate(anyString(), anyString(), eq(AnalysisNarrative.class), any()))
                .thenReturn(AnalysisTestData.narrative(Recommendation.HOLD, ""));
    }

    @Test
    void analysisStillWorksUncached() {
        long start = System.nanoTime();
        for (int i = 0; i < 2; i++) {
            assertThat(mvc.get().uri("/api/v1/analysis/AAPL"))
                    .hasStatusOk()
                    .bodyJson()
                    .hasPathSatisfying("$.ticker", v -> v.assertThat().isEqualTo("AAPL"))
                    .hasPathSatisfying("$.confidence", v -> v.assertThat().isEqualTo("HIGH"));
        }

        verify(vendor, times(2)).getFundamentals("AAPL"); // nothing could be cached
        verify(llm, times(2)).generate(anyString(), anyString(), eq(AnalysisNarrative.class), any());
        assertThat(Duration.ofNanos(System.nanoTime() - start)).as("no waiting on the dead Redis")
                .isLessThan(Duration.ofSeconds(10));
    }

    @Test
    void fundamentalsAndMarketOverviewStillWork() {
        assertThat(mvc.get().uri("/api/v1/companies/AAPL/fundamentals")).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/market/overview")).hasStatusOk();
    }
}
