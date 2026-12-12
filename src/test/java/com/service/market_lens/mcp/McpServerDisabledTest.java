package com.service.market_lens.mcp;

import io.modelcontextprotocol.server.McpSyncServer;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import static org.assertj.core.api.Assertions.assertThat;

/** {@code MCP_SERVER_ENABLED=false}: no endpoint, no tools, and the rest of the app is unaffected. */
@SpringBootTest(properties = "spring.ai.mcp.server.enabled=false")
@AutoConfigureMockMvc
class McpServerDisabledTest {

    @Autowired
    ApplicationContext context;

    @Autowired
    MockMvcTester mvc;

    @Test
    void noServerAndNoTools() {
        assertThat(context.getBeanNamesForType(McpSyncServer.class)).isEmpty();
        assertThat(context.getBeanNamesForType(MarketDataTools.class)).isEmpty();
        assertThat(context.getBeanNamesForType(ToolCallbackProvider.class)).isEmpty();
    }

    @Test
    void endpointIsGone() {
        assertThat(mvc.post().uri("/mcp").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .hasStatus(404);
    }
}
