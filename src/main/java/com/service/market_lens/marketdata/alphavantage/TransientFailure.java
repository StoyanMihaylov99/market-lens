package com.service.market_lens.marketdata.alphavantage;

import com.service.market_lens.marketdata.ProviderUnavailableException;

/**
 * Internal marker for a failure worth retrying: HTTP 5xx, a timeout or a connection failure. Only these are retried
 * and counted by the circuit breaker; everything else (unknown ticker, rate limit, unreadable body, 4xx) fails at once.
 * <p>
 * Never leaves the adapter: once retries are exhausted the wrapped {@link ProviderUnavailableException} is thrown, so
 * callers only ever see the port's exceptions. No stack trace of its own: the wrapped exception carries the cause.
 */
final class TransientFailure extends RuntimeException {

    private final ProviderUnavailableException failure;

    TransientFailure(ProviderUnavailableException failure) {
        super(failure.getMessage(), failure, false, false);
        this.failure = failure;
    }

    ProviderUnavailableException failure() {
        return failure;
    }
}
