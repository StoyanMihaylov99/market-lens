package com.service.market_lens.marketdata.alphavantage;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;

import java.time.Duration;

/** Retry and circuit breaker for adapter tests: the production failure rules, test-sized numbers, no real waiting. */
final class TestResilience {

    private TestResilience() {
    }

    /** {@code maxAttempts} calls in total, 1 ms apart. */
    static Retry retry(int maxAttempts) {
        RetryConfig.Builder<Object> builder = RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .waitDuration(Duration.ofMillis(1));
        AlphaVantageConfiguration.retryOnlyTransientFailures(builder);
        return Retry.of("alphavantage-test", builder.build());
    }

    /** Opens once {@code failures} of the last {@code failures} calls failed, and stays open for the test. */
    static CircuitBreaker circuitBreaker(int failures) {
        return circuitBreaker(failures, Duration.ofHours(1));
    }

    /** Like production: no automatic transition, the first call after {@code openFor} is the half-open trial. */
    static CircuitBreaker circuitBreaker(int failures, Duration openFor) {
        CircuitBreakerConfig.Builder builder = CircuitBreakerConfig.custom()
                .slidingWindowSize(failures)
                .minimumNumberOfCalls(failures)
                .failureRateThreshold(100)
                .waitDurationInOpenState(openFor)
                .permittedNumberOfCallsInHalfOpenState(1)
                .automaticTransitionFromOpenToHalfOpenEnabled(false);
        AlphaVantageConfiguration.countOnlyTransientFailures(builder);
        return CircuitBreaker.of("alphavantage-test", builder.build());
    }

    /** A circuit breaker that won't open within a test. */
    static CircuitBreaker closedCircuit() {
        return circuitBreaker(100);
    }
}
