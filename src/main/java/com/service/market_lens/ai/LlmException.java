package com.service.market_lens.ai;

import org.jspecify.annotations.Nullable;

/**
 * The LLM did not deliver usable output: the provider failed (unreachable, rejected the key, refused), or every
 * attempt returned output that failed validation. Maps to HTTP 502: an upstream service misbehaved.
 * The message is for logs; it never contains prompts, keys or model output.
 */
public class LlmException extends RuntimeException {

    public LlmException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
