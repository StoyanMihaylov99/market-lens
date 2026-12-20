package com.service.market_lens;


import com.service.market_lens.ai.StructuredOutputClient;
import com.service.market_lens.analysis.AnalysisNarrative;
import com.service.market_lens.analysis.AnalysisTestData;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.VendorAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Caching against a real Redis (Testcontainers): the full application with the vendor adapter and the LLM mocked.
 * Skipped when no Docker is available; CI has it.
 */
@SpringBootTest(properties = {
        "marketlens.market-data.provider=stub",
        "marketlens.market-context.indices[0].symbol=SPY",
        "marketlens.market-context.indices[0].name=S&P 500 (SPY)",
        "marketlens.cache.ttl.analysis=7m"})
@AutoConfigureMockMvc
@Import({StubMarketData.class, TestDatabase.class})
@Testcontainers(disabledWithoutDocker = true)
class CachingIT {

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Autowired
    MockMvcTester mvc;

    @Autowired
    @VendorAdapter
    MarketDataProvider vendor;

    @Autowired
    StringRedisTemplate redis;

    @MockitoBean
    StructuredOutputClient llm;

    @BeforeEach
    void setUp() {
        redis.execute(connection -> {
            connection.serverCommands().flushAll();
            return null;
        }, true);
        StubMarketData.answerFromFixtures(vendor);
        when(llm.generate(anyString(), anyString(), eq(AnalysisNarrative.class), any()))
                .thenReturn(AnalysisTestData.narrative(Recommendation.HOLD, ""));
    }

    private void verifyLlmCalls(int times) {
        verify(llm, times(times)).generate(anyString(), anyString(), eq(AnalysisNarrative.class), any());
    }

    @Test
    void secondAnalysisIsServedFromTheCache() {
        assertThat(mvc.get().uri("/api/v1/analysis/AAPL")).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/analysis/aapl")) // same entry: tickers are upper-cased first
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.ticker", v -> v.assertThat().isEqualTo("AAPL"))
                .hasPathSatisfying("$.summary", v -> v.assertThat().isEqualTo("Profitable and growing, but expensive."));

        verify(vendor, times(1)).getFundamentals("AAPL");
        verify(vendor, times(1)).getRecentEarnings("AAPL", 8);
        verify(vendor, times(1)).getIndices(List.of("SPY"));
        verifyLlmCalls(1);
        assertThat(redis.keys("*")).containsExactlyInAnyOrder(
                "analysis::AAPL", "fundamentals::AAPL", "earnings::AAPL:8", "indices::SPY");
    }

    @Test
    void entriesExpireAfterTheirConfiguredTtl() {
        assertThat(mvc.get().uri("/api/v1/analysis/AAPL")).hasStatusOk();

        assertThat(redis.getExpire("analysis::AAPL", TimeUnit.SECONDS)).isBetween(7 * 60L - 30, 7 * 60L);
        assertThat(redis.getExpire("fundamentals::AAPL", TimeUnit.SECONDS)).isBetween(24 * 3600L - 30, 24 * 3600L);
        assertThat(redis.getExpire("earnings::AAPL:8", TimeUnit.SECONDS)).isBetween(24 * 3600L - 30, 24 * 3600L);
        assertThat(redis.getExpire("indices::SPY", TimeUnit.SECONDS)).isBetween(15 * 60L - 30, 15 * 60L);
    }

    @Test
    void expiredAnalysisIsBuiltAgainFromTheStillCachedProviderData() {
        assertThat(mvc.get().uri("/api/v1/analysis/AAPL")).hasStatusOk();
        redis.delete("analysis::AAPL"); // what expiry does

        assertThat(mvc.get().uri("/api/v1/analysis/AAPL")).hasStatusOk();

        verifyLlmCalls(2);
        verify(vendor, times(1)).getFundamentals("AAPL");
    }

    @Test
    void otherEndpointsShareTheProviderCache() {
        assertThat(mvc.get().uri("/api/v1/analysis/AAPL")).hasStatusOk();

        assertThat(mvc.get().uri("/api/v1/companies/AAPL/fundamentals")).hasStatusOk();
        assertThat(mvc.get().uri("/api/v1/market/overview")).hasStatusOk();

        verify(vendor, times(1)).getFundamentals("AAPL");
        verify(vendor, times(1)).getIndices(List.of("SPY"));
    }

    @Test
    void refreshWritesANewAnalysisOverTheCachedOne() {
        assertThat(mvc.get().uri("/api/v1/analysis/AAPL")).hasStatusOk();
        when(llm.generate(anyString(), anyString(), eq(AnalysisNarrative.class), any()))
                .thenReturn(AnalysisTestData.narrative(Recommendation.BUY, "EPS beat and 11.72% growth"));

        assertThat(mvc.get().uri("/api/v1/analysis/AAPL?refresh=true"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.recommendation", v -> v.assertThat().isEqualTo("BUY"));
        assertThat(mvc.get().uri("/api/v1/analysis/AAPL")) // the cache now holds the refreshed one
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.recommendation", v -> v.assertThat().isEqualTo("BUY"));

        verifyLlmCalls(2);
        verify(vendor, times(1)).getFundamentals("AAPL");
    }

    @Test
    void degradedAnalysisIsNotCached() {
        when(vendor.getIndices(List.of("SPY"))).thenThrow(new ProviderUnavailableException("stub", "HTTP 503", null));

        assertThat(mvc.get().uri("/api/v1/analysis/AAPL"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.market", v -> v.assertThat().isNull())
                .hasPathSatisfying("$.confidence", v -> v.assertThat().isEqualTo("MEDIUM"));
        assertThat(redis.hasKey("analysis::AAPL")).isFalse();
        assertThat(redis.hasKey("indices::SPY")).as("failures are never cached").isFalse();
        assertThat(redis.hasKey("fundamentals::AAPL")).as("what did succeed is kept").isTrue();

        StubMarketData.answerFromFixtures(vendor); // the provider recovers
        assertThat(mvc.get().uri("/api/v1/analysis/AAPL"))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.confidence", v -> v.assertThat().isEqualTo("HIGH"));
        verifyLlmCalls(2);
        verify(vendor, never()).getFundamentals("AAPL"); // reset above: served from the cache
        assertThat(redis.hasKey("analysis::AAPL")).isTrue();
    }

    @Test
    void unknownTickerIsNotCached() {
        when(vendor.getFundamentals("NOPE")).thenThrow(new com.service.market_lens.marketdata.TickerNotFoundException("NOPE"));

        assertThat(mvc.get().uri("/api/v1/analysis/NOPE")).hasStatus(404);
        assertThat(mvc.get().uri("/api/v1/analysis/NOPE")).hasStatus(404);

        verify(vendor, times(2)).getFundamentals("NOPE");
        assertThat(redis.keys("*NOPE*")).isEmpty();
    }
}
