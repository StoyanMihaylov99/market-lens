package com.service.market_lens.mcp;

import com.service.market_lens.StubMarketData;
import com.service.market_lens.TestDatabase;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.TickerNotFoundException;
import com.service.market_lens.marketdata.VendorAdapter;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * The exit criterion as a test: an MCP client (the SDK's, over Streamable HTTP) connects to the running app, lists the
 * tools and calls each one. Market data comes from the recorded fixtures (no network; Docker only for the database);
 * no cache, so every call reaches the services.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "marketlens.market-data.provider=stub",
        "marketlens.market-context.indices[0].symbol=SPY",
        "marketlens.market-context.indices[0].name=S&P 500 (SPY)",
        "spring.cache.type=none"})
@Testcontainers(disabledWithoutDocker = true)
@Import({StubMarketData.class, TestDatabase.class})
class McpServerIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    int port;

    @Autowired
    @VendorAdapter
    MarketDataProvider vendor;

    private McpSyncClient client;
    private McpSchema.InitializeResult initialized;

    @BeforeEach
    void connect() {
        StubMarketData.answerFromFixtures(vendor);
        client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + port).build())
                .requestTimeout(Duration.ofSeconds(10))
                .build();
        initialized = client.initialize();
    }

    @AfterEach
    void disconnect() {
        client.closeGracefully();
    }

    @Test
    void serverOffersToolsOnly() {
        assertThat(initialized.serverInfo().name()).isEqualTo("market-lens");
        assertThat(initialized.instructions()).contains("Not financial advice");
        assertThat(initialized.capabilities().tools()).isNotNull();
        assertThat(initialized.capabilities().resources()).isNull();
        assertThat(initialized.capabilities().prompts()).isNull();
    }

    @Test
    void listsTheThreeTools() {
        assertThat(client.listTools().tools())
                .extracting(McpSchema.Tool::name)
                .containsExactlyInAnyOrder("get_company_fundamentals", "get_recent_earnings", "get_market_overview");
        assertThat(client.listTools().tools()).allSatisfy(tool -> assertThat(tool.description()).isNotBlank());
    }

    @Test
    void getCompanyFundamentals() {
        JsonNode result = success(call("get_company_fundamentals", Map.of("ticker", "aapl")));

        assertThat(result.at("/ticker").asString()).isEqualTo("AAPL");
        assertThat(result.at("/metrics/netMargin").decimalValue()).isEqualByComparingTo("0.2760");
        assertThat(result.at("/score/value").asInt()).isEqualTo(63);
        assertThat(result.at("/rules").size()).isEqualTo(6);
    }

    @Test
    void getRecentEarnings() {
        JsonNode result = success(call("get_recent_earnings", Map.of("ticker", "AAPL")));

        assertThat(result.at("/available").asBoolean()).isTrue();
        assertThat(result.at("/comparison/latest/reportDate").isString()).isTrue();
        assertThat(result.at("/comparison/epsOutcome").asString()).isNotBlank();
    }

    @Test
    void getMarketOverview() {
        JsonNode result = success(call("get_market_overview", Map.of()));

        assertThat(result.at("/indices/0/symbol").asString()).isEqualTo("SPY");
        assertThat(result.at("/overallTrend").asString()).isNotBlank();
        assertThat(result.at("/description").asString()).isNotBlank();
    }

    @Test
    void failuresComeBackAsToolErrors() {
        when(vendor.getFundamentals("NOPE")).thenThrow(new TickerNotFoundException("NOPE"));

        assertThat(error(call("get_company_fundamentals", Map.of("ticker", "NOPE"))))
                .isEqualTo("No market data found for ticker 'NOPE'. Check the symbol.");
        assertThat(error(call("get_recent_earnings", Map.of("ticker", "not a ticker"))))
                .startsWith("Invalid ticker");
        assertThat(error(call("get_company_fundamentals", Map.of())))   // the SDK checks the input schema first
                .contains("required property 'ticker' not found");
    }

    @Test
    void browserRequestsFromOtherOriginsAreRejected() throws Exception {
        assertThat(initializeWithOrigin("http://evil.example").statusCode()).isEqualTo(403);
        assertThat(initializeWithOrigin("http://localhost:4200").statusCode()).isEqualTo(200);
    }

    private McpSchema.CallToolResult call(String tool, Map<String, Object> arguments) {
        return client.callTool(new McpSchema.CallToolRequest(tool, arguments, null));
    }

    private static JsonNode success(McpSchema.CallToolResult result) {
        assertThat(result.isError()).as(text(result)).isFalse();
        return JSON.readTree(text(result));
    }

    private static String error(McpSchema.CallToolResult result) {
        assertThat(result.isError()).as(text(result)).isTrue();
        return text(result);
    }

    private static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().getFirst()).text();
    }

    private HttpResponse<String> initializeWithOrigin(String origin) throws Exception {
        String initialize = """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",
                "capabilities":{},"clientInfo":{"name":"origin-test","version":"1"}}}""";
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp"))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .header("Origin", origin)
                    .POST(HttpRequest.BodyPublishers.ofString(initialize))
                    .build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
