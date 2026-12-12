package com.service.market_lens.marketdata.alphavantage;

import com.service.market_lens.config.MarketLensProperties;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.VendorAdapter;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.common.circuitbreaker.configuration.CircuitBreakerConfigCustomizer;
import io.github.resilience4j.common.retry.configuration.RetryConfigCustomizer;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

/**
 * Wires the Alpha Vantage adapter. Active only when {@code marketlens.market-data.provider=alphavantage}
 * ({@code MARKET_DATA_PROVIDER}), so another vendor's adapter can replace it with a config change.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "marketlens.market-data.provider", havingValue = AlphaVantageConfiguration.PROVIDER)
class AlphaVantageConfiguration {

    /** Value of {@code MARKET_DATA_PROVIDER} that selects this adapter; also the name used in exceptions. */
    static final String PROVIDER = "alphavantage";

    private static final Logger log = LoggerFactory.getLogger(AlphaVantageConfiguration.class);

    /**
     * {@code RestClient} dedicated to Alpha Vantage: base URL, timeouts and API key are fixed here, so the
     * adapter only says which {@code function} and {@code symbol} it wants.
     *
     * @param builder Boot's auto-configured builder (a fresh instance per injection point), already carrying
     *                Jackson converters and observation/metrics support
     */
    @Bean
    RestClient alphaVantageRestClient(RestClient.Builder builder,
                                      AlphaVantageProperties properties,
                                      MarketLensProperties appProperties) {
        String apiKey = appProperties.marketData().apiKey();
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("MARKET_DATA_API_KEY is not set: Alpha Vantage requests will fail until it is configured");
        }
        var settings = HttpClientSettings.defaults()
                .withTimeouts(properties.connectTimeout(), properties.readTimeout());
        return builder
                .baseUrl(properties.baseUrl().toString())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .requestInterceptor(new ApiKeyInterceptor(apiKey))
                .build();
    }

    /**
     * The vendor adapter. Features inject the cached {@code MarketDataProvider} that wraps it, never this bean directly
     * ({@link VendorAdapter}). {@code JsonMapper} is Boot's auto-configured Jackson 3 mapper; the clock stamps
     * {@code CompanyFundamentals.fetchedAt}. Retry and circuit breaker come from the Resilience4j registries, configured
     * under {@code resilience4j.*.instances.alphavantage}.
     */
    @Bean
    @VendorAdapter
    MarketDataProvider alphaVantageMarketDataProvider(RestClient alphaVantageRestClient,
                                                      JsonMapper jsonMapper,
                                                      AlphaVantageProperties properties,
                                                      RetryRegistry retryRegistry,
                                                      CircuitBreakerRegistry circuitBreakerRegistry) {
        Retry retry = retryRegistry.retry(PROVIDER);
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(PROVIDER);
        retry.getEventPublisher().onRetry(event -> log.warn("Alpha Vantage attempt {} failed, retrying in {}: {}",
                event.getNumberOfRetryAttempts(), event.getWaitInterval(), message(event.getLastThrowable())));
        circuitBreaker.getEventPublisher().onStateTransition(event -> log.warn("Alpha Vantage circuit breaker: {}",
                event.getStateTransition()));
        return new AlphaVantageMarketDataProvider(alphaVantageRestClient, jsonMapper,
                new RequestThrottle(properties.minRequestInterval()), retry, circuitBreaker, Clock.systemUTC());
    }

    /**
     * What counts as a failure is code, not configuration: only {@link TransientFailure}s (5xx, timeouts, connection
     * failures) are retried. Attempts, backoff: {@code resilience4j.retry.instances.alphavantage}.
     */
    @Bean
    RetryConfigCustomizer alphaVantageRetryCustomizer() {
        return RetryConfigCustomizer.of(PROVIDER, AlphaVantageConfiguration::retryOnlyTransientFailures);
    }

    /**
     * Only {@link TransientFailure}s count against the circuit; an unknown ticker or a rate limit says nothing about
     * the vendor's health. Thresholds: {@code resilience4j.circuitbreaker.instances.alphavantage}.
     */
    @Bean
    CircuitBreakerConfigCustomizer alphaVantageCircuitBreakerCustomizer() {
        return CircuitBreakerConfigCustomizer.of(PROVIDER, AlphaVantageConfiguration::countOnlyTransientFailures);
    }

    /** Shared with the tests, so they exercise the production rule. */
    static void retryOnlyTransientFailures(RetryConfig.Builder<?> builder) {
        builder.retryOnException(TransientFailure.class::isInstance);
    }

    static void countOnlyTransientFailures(CircuitBreakerConfig.Builder builder) {
        builder.recordException(TransientFailure.class::isInstance);
    }

    private static String message(Throwable throwable) {
        return throwable == null ? "unknown" : throwable.getMessage();
    }
}
