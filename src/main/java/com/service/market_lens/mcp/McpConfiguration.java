package com.service.market_lens.mcp;

import com.service.market_lens.analysis.FundamentalsService;
import com.service.market_lens.analysis.MarketContextService;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.modelcontextprotocol.json.jackson3.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStreamableServerTransportProvider;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * The MCP server: Spring AI's starter serves every {@link ToolCallbackProvider} bean at {@code /mcp} (Streamable HTTP,
 * on the app's own port). Off with {@code spring.ai.mcp.server.enabled=false} (env {@code MCP_SERVER_ENABLED}), which
 * also leaves these beans out.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(name = "spring.ai.mcp.server.enabled", matchIfMissing = true)
@EnableConfigurationProperties(McpProperties.class)
class McpConfiguration {

    /** Resilience4j rate limiter shared by all tool calls; numbers in {@code resilience4j.ratelimiter.instances}. */
    static final String RATE_LIMITER = "mcp-tools";

    @Bean
    MarketDataTools marketDataTools(FundamentalsService fundamentalsService, MarketContextService marketContextService,
                                    RateLimiterRegistry rateLimiters) {
        return new MarketDataTools(fundamentalsService, marketContextService, rateLimiters.rateLimiter(RATE_LIMITER));
    }

    @Bean
    ToolCallbackProvider marketDataToolCallbacks(MarketDataTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }

    /**
     * Replaces the starter's transport (same settings) to add what it leaves out: an {@code Origin} check, which the
     * MCP specification requires against DNS rebinding, and dropping abandoned sessions.
     */
    @Bean
    @ConditionalOnProperty(name = "spring.ai.mcp.server.protocol", havingValue = "streamable", matchIfMissing = true)
    WebMvcStreamableServerTransportProvider webMvcStreamableServerTransportProvider(
            @Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper, McpServerStreamableHttpProperties transport,
            McpProperties properties) {
        return WebMvcStreamableServerTransportProvider.builder()
                .jsonMapper(new JacksonMcpJsonMapper(jsonMapper))
                .mcpEndpoint(transport.getMcpEndpoint())
                .keepAliveInterval(transport.getKeepAliveInterval())
                .disallowDelete(transport.isDisallowDelete())
                .securityValidator(DefaultServerTransportSecurityValidator.builder()
                        .allowedOrigins(properties.allowedOrigins())
                        .build())
                .sessionIdleTimeout(properties.sessionIdleTimeout())
                .build();
    }
}
