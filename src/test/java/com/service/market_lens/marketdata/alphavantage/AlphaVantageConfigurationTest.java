package com.service.market_lens.marketdata.alphavantage;

import com.service.market_lens.config.MarketLensProperties;
import com.service.market_lens.marketdata.MarketDataProvider;
import com.service.market_lens.marketdata.ProviderRateLimitedException;
import com.service.market_lens.marketdata.ProviderUnavailableException;
import com.service.market_lens.marketdata.TickerNotFoundException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.springboot.circuitbreaker.autoconfigure.CircuitBreakerAutoConfiguration;
import io.github.resilience4j.springboot.retry.autoconfigure.RetryAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class AlphaVantageConfigurationTest {

    @Configuration
    @EnableConfigurationProperties({MarketLensProperties.class, AlphaVantageProperties.class})
    static class Props {
    }

    // Small context: our properties + the adapter config + a plain RestClient.Builder (stands in for Boot's).
    // Resilience4j's own auto-configuration builds the registries, as in the app, so the customizers are applied.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RetryAutoConfiguration.class, CircuitBreakerAutoConfiguration.class))
            .withUserConfiguration(Props.class, AlphaVantageConfiguration.class)
            .withBean(RestClient.Builder.class, RestClient::builder)
            .withBean(JsonMapper.class, () -> JsonMapper.builder().build())
            .withPropertyValues(
                    "marketlens.market-data.alphavantage.base-url=https://www.alphavantage.co",
                    "marketlens.market-data.alphavantage.connect-timeout=2s",
                    "marketlens.market-data.alphavantage.read-timeout=7s",
                    "marketlens.market-data.alphavantage.min-request-interval=1s",
                    "resilience4j.retry.instances.alphavantage.max-attempts=3",
                    "resilience4j.circuitbreaker.instances.alphavantage.minimum-number-of-calls=5");

    @Test
    void createsRestClientAndProviderWhenProviderIsAlphaVantage() {
        runner.withPropertyValues("marketlens.market-data.provider=alphavantage")
                .run(context -> {
                    assertThat(context).hasSingleBean(RestClient.class);
                    assertThat(context).getBean(MarketDataProvider.class)
                            .isInstanceOf(AlphaVantageMarketDataProvider.class);
                });
    }

    @Test
    void staysOffForAnotherProvider() {
        runner.withPropertyValues("marketlens.market-data.provider=someothervendor")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(RestClient.class);
                    assertThat(context).doesNotHaveBean(MarketDataProvider.class);
                });
    }

    @Test
    void startsWithoutApiKey() {
        runner.withPropertyValues("marketlens.market-data.provider=alphavantage")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void bindsConnectionSettings() {
        runner.withPropertyValues("marketlens.market-data.provider=alphavantage")
                .run(context -> {
                    var props = context.getBean(AlphaVantageProperties.class);
                    assertThat(props.baseUrl()).isEqualTo(URI.create("https://www.alphavantage.co"));
                    assertThat(props.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
                    assertThat(props.readTimeout()).isEqualTo(Duration.ofSeconds(7));
                    assertThat(props.minRequestInterval()).isEqualTo(Duration.ofSeconds(1));
                });
    }

    @Test
    void missingBaseUrlFailsStartup() {
        runner.withPropertyValues(
                        "marketlens.market-data.provider=alphavantage",
                        "marketlens.market-data.alphavantage.base-url=")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void onlyTransientFailuresAreRetriedAndCounted() {
        var transientFailure = new TransientFailure(new ProviderUnavailableException("alphavantage", "HTTP 503", null));
        var permanent = new ProviderUnavailableException("alphavantage", "unreadable response", null);
        var notFound = new TickerNotFoundException("NOPE");
        var rateLimited = new ProviderRateLimitedException("alphavantage", null);

        runner.withPropertyValues("marketlens.market-data.provider=alphavantage")
                .run(context -> {
                    var retry = context.getBean(RetryRegistry.class).retry(AlphaVantageConfiguration.PROVIDER)
                            .getRetryConfig();
                    assertThat(retry.getMaxAttempts()).as("from the properties").isEqualTo(3);
                    assertThat(retry.getExceptionPredicate().test(transientFailure)).isTrue();
                    assertThat(retry.getExceptionPredicate().test(permanent)).isFalse();
                    assertThat(retry.getExceptionPredicate().test(notFound)).isFalse();
                    assertThat(retry.getExceptionPredicate().test(rateLimited)).isFalse();

                    var circuit = context.getBean(CircuitBreakerRegistry.class)
                            .circuitBreaker(AlphaVantageConfiguration.PROVIDER).getCircuitBreakerConfig();
                    assertThat(circuit.getMinimumNumberOfCalls()).as("from the properties").isEqualTo(5);
                    assertThat(circuit.getRecordExceptionPredicate().test(transientFailure)).isTrue();
                    assertThat(circuit.getRecordExceptionPredicate().test(notFound)).isFalse();
                    assertThat(circuit.getRecordExceptionPredicate().test(rateLimited)).isFalse();
                });
    }
}
