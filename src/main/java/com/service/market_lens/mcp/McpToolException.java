package com.service.market_lens.mcp;

/**
 * A tool call failed in a way the MCP client should hear about. The message goes to the client verbatim (Spring AI turns
 * it into a tool result with {@code isError: true}), so it must be safe and actionable: no vendor details, URLs or keys.
 * No stack trace: the cause, if any, has already been logged.
 */
final class McpToolException extends RuntimeException {

    McpToolException(String clientMessage) {
        super(clientMessage, null, false, false);
    }
}
