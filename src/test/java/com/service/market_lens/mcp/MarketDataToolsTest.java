package com.service.market_lens.mcp;

import com.service.market_lens.analysis.AnalysisTestData;
import com.service.market_lens.analysis.FundamentalsAnalysis;
import com.service.market_lens.analysis.FundamentalsService;
import com.service.market_lens.analysis.MarketContextService;
import com.service.market_lens.analysis.scoring.Confidence;
import com.service.market_lens.analysis.scoring.Recommendation;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MarketDataToolsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final FundamentalsService fundamentals = mock(FundamentalsService.class);
    private final MarketContextService marketContext = mock(MarketContextService.class);
    private final RateLimiter rateLimiter = RateLimiter.of("test", RateLimiterConfig.custom()
            .limitForPeriod(100).limitRefreshPeriod(Duration.ofMinutes(1)).timeoutDuration(Duration.ZERO).build());
    private final MarketDataTools tools = new MarketDataTools(fundamentals, marketContext, rateLimiter);

    // ----- results -----

    @Test
    void fundamentalsCarryMetricsScoreAndRules() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());

        var result = tools.getCompanyFundamentals("aapl");   // normalised before the service sees it

        assertThat(result.ticker()).isEqualTo("AAPL");
        assertThat(result.metrics().netMargin()).isEqualByComparingTo("0.2760");
        assertThat(result.score().value()).isEqualTo(63);
        assertThat(result.score().recommendation()).isEqualTo(Recommendation.HOLD);
        assertThat(result.score().confidence()).isEqualTo(Confidence.HIGH);
        assertThat(result.rules()).hasSize(6);
        assertThat(result.earningsUnavailable()).isFalse();
        assertThat(result.dataAsOf()).isEqualTo(AnalysisTestData.apple().dataAsOf());
        assertThat(result.disclaimer()).contains("Not financial advice");
    }

    @Test
    void recentEarningsCarryTheComparison() {
        FundamentalsAnalysis apple = AnalysisTestData.apple();
        when(fundamentals.analyze("BRK.B")).thenReturn(apple);

        var result = tools.getRecentEarnings("brk.b");

        assertThat(result.available()).isTrue();
        assertThat(result.comparison()).isEqualTo(apple.earnings());
        assertThat(result.comparison().latest()).isNotNull();
        assertThat(result.comparison().previous()).isNotNull();
    }

    @Test
    void recentEarningsSayWhenTheyCouldNotBeFetched() {
        FundamentalsAnalysis apple = AnalysisTestData.apple();
        when(fundamentals.analyze("AAPL")).thenReturn(new FundamentalsAnalysis(apple.ticker(), apple.metrics(),
                apple.earnings(), apple.score(), apple.dataAsOf(), true));

        assertThat(tools.getRecentEarnings("AAPL").available()).isFalse();
        assertThat(tools.getCompanyFundamentals("AAPL").earningsUnavailable()).isTrue();
    }

    @Test
    void marketOverviewCarriesTheContext() {
        when(marketContext.overview()).thenReturn(AnalysisTestData.market());

        var result = tools.getMarketOverview();

        assertThat(result.indices()).extracting(i -> i.symbol()).containsExactly("SPY");
        assertThat(result.unavailable()).containsExactly("QQQ");
        assertThat(result.overallTrend()).isEqualTo(AnalysisTestData.market().overallTrend());
        assertThat(result.description()).isEqualTo(AnalysisTestData.market().description());
        assertThat(result.disclaimer()).contains("Not financial advice");
    }

    // ----- validation and rate limiting -----

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"---", ".AAPL", "TOOLONGTICKER1", "AAPL;DROP", "AA PL", "ÄPPL"})
    void invalidTickersAreRejectedBeforeAnyCall(String ticker) {
        assertThatThrownBy(() -> tools.getCompanyFundamentals(ticker))
                .isInstanceOf(McpToolException.class).hasMessageStartingWith("Invalid ticker");
        assertThatThrownBy(() -> tools.getRecentEarnings(ticker))
                .isInstanceOf(McpToolException.class).hasMessageStartingWith("Invalid ticker");

        verify(fundamentals, never()).analyze(anyString());
        assertThat(rateLimiter.getMetrics().getAvailablePermissions()).as("no permit spent").isEqualTo(100);
    }

    @Test
    void callsBeyondTheRateLimitAreRejected() {
        var limited = new MarketDataTools(fundamentals, marketContext, RateLimiter.of("one", RateLimiterConfig.custom()
                .limitForPeriod(1).limitRefreshPeriod(Duration.ofSeconds(90)).timeoutDuration(Duration.ZERO).build()));
        when(marketContext.overview()).thenReturn(AnalysisTestData.market());
        limited.getMarketOverview();

        assertThatThrownBy(limited::getMarketOverview)
                .isInstanceOf(McpToolException.class).hasMessage("Too many tool calls. Try again in 90 seconds.");
        assertThatThrownBy(() -> limited.getCompanyFundamentals("AAPL")).isInstanceOf(McpToolException.class);
        verify(fundamentals, never()).analyze(anyString());
    }

    // ----- failures become safe messages -----

    @Test
    void unknownTicker() {
        when(fundamentals.analyze("NOPE")).thenThrow(new TickerNotFoundException("NOPE"));

        assertThatThrownBy(() -> tools.getCompanyFundamentals("nope"))
                .isInstanceOf(McpToolException.class)
                .hasMessage("No market data found for ticker 'NOPE'. Check the symbol.");
    }

    @Test
    void providerRateLimitSaysWhenToRetry() {
        when(fundamentals.analyze("AAPL")).thenThrow(new ProviderRateLimitedException("alphavantage",
                Duration.ofMillis(30_500)));
        when(marketContext.overview()).thenThrow(new ProviderRateLimitedException("alphavantage", null));

        assertThatThrownBy(() -> tools.getCompanyFundamentals("AAPL")).hasMessage(
                "The market data provider's request limit has been reached. Try again in 31 seconds.");
        assertThatThrownBy(tools::getMarketOverview).hasMessage(
                "The market data provider's request limit has been reached. Try again later.");
    }

    @Test
    void providerOutageIsDescribedGenerically() {
        when(fundamentals.analyze("AAPL")).thenThrow(new ProviderUnavailableException("alphavantage",
                "HTTP 503 (vendor detail)", null));

        assertThatThrownBy(() -> tools.getRecentEarnings("AAPL"))
                .isInstanceOf(McpToolException.class)
                .hasMessage("The market data provider is not responding. Try again later.");
    }

    @Test
    void unexpectedFailuresRevealNothing() {
        when(marketContext.overview()).thenThrow(new IllegalStateException("internal detail"));

        assertThatThrownBy(tools::getMarketOverview)
                .isInstanceOf(McpToolException.class).hasMessage("An unexpected error occurred.");
    }

    // ----- what the MCP client sees: Spring AI tool callbacks over this class -----

    @Test
    void exposesThreeDescribedTools() {
        Map<String, ToolCallback> callbacks = callbacks();

        assertThat(callbacks).containsOnlyKeys("get_company_fundamentals", "get_recent_earnings", "get_market_overview");
        callbacks.values().forEach(callback -> assertThat(callback.getToolDefinition().description())
                .as(callback.getToolDefinition().name())
                .contains("decimal fractions", "0.04 means 4%", "not financial advice"));
    }

    @Test
    void tickerIsARequiredDescribedParameter() {
        for (String tool : List.of("get_company_fundamentals", "get_recent_earnings")) {
            JsonNode schema = JSON.readTree(callbacks().get(tool).getToolDefinition().inputSchema());
            assertThat(schema.at("/required").values()).extracting(JsonNode::asString).containsExactly("ticker");
            assertThat(schema.at("/properties/ticker/type").asString()).isEqualTo("string");
            assertThat(schema.at("/properties/ticker/description").asString()).contains("AAPL", "BRK.B");
        }
        JsonNode overview = JSON.readTree(callbacks().get("get_market_overview").getToolDefinition().inputSchema());
        assertThat(overview.at("/properties").isEmpty()).isTrue();
    }

    @Test
    void resultIsJsonWithIsoDatesAndFractionsAsNumbers() {
        when(fundamentals.analyze("AAPL")).thenReturn(AnalysisTestData.apple());

        JsonNode result = JSON.readTree(callbacks().get("get_company_fundamentals").call("{\"ticker\":\"aapl\"}"));

        assertThat(result.at("/ticker").asString()).isEqualTo("AAPL");
        assertThat(result.at("/metrics/netMargin").isNumber()).isTrue();
        assertThat(result.at("/metrics/netMargin").decimalValue()).isEqualByComparingTo("0.2760");
        assertThat(result.at("/score/recommendation").asString()).isEqualTo("HOLD");
        assertThat(result.at("/dataAsOf").asString()).isEqualTo("2026-11-20T12:00:00Z");
    }

    @Test
    void failureReachesTheClientAsItsMessage() {
        assertThatThrownBy(() -> callbacks().get("get_recent_earnings").call("{\"ticker\":\"$$$\"}"))
                .isInstanceOf(ToolExecutionException.class)
                .hasMessageStartingWith("Invalid ticker");
    }

    private Map<String, ToolCallback> callbacks() {
        return Arrays.stream(MethodToolCallbackProvider.builder().toolObjects(tools).build().getToolCallbacks())
                .collect(Collectors.toMap(c -> c.getToolDefinition().name(), Function.identity()));
    }
}
