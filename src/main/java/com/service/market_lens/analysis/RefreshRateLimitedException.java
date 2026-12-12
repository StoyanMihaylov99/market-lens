package com.service.market_lens.analysis;

import java.time.Duration;
import java.util.Objects;

/**
 * Too many {@code ?refresh=true} requests: each one bypasses the analysis cache and costs an LLM call, so they are
 * limited ({@code resilience4j.ratelimiter.instances.analysis-refresh}). Maps to HTTP 429 with {@code Retry-After}.
 * The cached analysis can still be read without {@code refresh}.
 */
public class RefreshRateLimitedException extends RuntimeException {

    private final Duration retryAfter;

    /** @param retryAfter at most this long until a refresh is allowed again (the limiter's refresh period) */
    public RefreshRateLimitedException(Duration retryAfter) {
        super("Analysis refresh limit reached; retry after at most " + retryAfter);
        this.retryAfter = Objects.requireNonNull(retryAfter);
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
