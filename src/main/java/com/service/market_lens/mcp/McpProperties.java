package com.service.market_lens.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Our settings for the MCP endpoint ({@code marketlens.mcp}). The endpoint itself (path, on/off) is Spring AI's
 * {@code spring.ai.mcp.server.*}.
 *
 * @param allowedOrigins     browser origins allowed to call the endpoint, e.g. {@code http://localhost:*} (any port).
 *                           A request with another {@code Origin} header gets 403: a web page must not be able to
 *                           drive the tools (DNS rebinding). Clients that send no {@code Origin} (desktop apps, the
 *                           MCP SDKs) are not affected.
 * @param sessionIdleTimeout an MCP session without any request for this long is dropped (the client starts a new one)
 */
@ConfigurationProperties("marketlens.mcp")
record McpProperties(List<String> allowedOrigins, Duration sessionIdleTimeout) {

    McpProperties {
        allowedOrigins = List.copyOf(Objects.requireNonNull(allowedOrigins, "set marketlens.mcp.allowed-origins"));
        Objects.requireNonNull(sessionIdleTimeout, "set marketlens.mcp.session-idle-timeout");
        if (sessionIdleTimeout.isNegative() || sessionIdleTimeout.isZero()) {
            throw new IllegalArgumentException("marketlens.mcp.session-idle-timeout must be positive");
        }
    }
}
