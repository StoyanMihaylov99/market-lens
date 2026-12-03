package com.service.market_lens.analysis;

import com.service.market_lens.metrics.MarketThresholds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MarketContextPropertiesTest {

    @Configuration
    @EnableConfigurationProperties({MarketContextProperties.class, EarningsProperties.class})
    static class Config {
    }

    /** Loads the real application.yaml and the market-context.yaml it imports. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Config.class, AnalysisConfiguration.class);

    @Test
    void defaults() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            MarketContextProperties properties = context.getBean(MarketContextProperties.class);
            assertThat(properties.indices()).extracting(MarketContextProperties.Index::symbol)
                    .containsExactly("SPY", "QQQ", "DIA");
            assertThat(properties.indices()).allSatisfy(index -> assertThat(index.name()).isNotBlank());
            assertThat(context.getBean(MarketThresholds.class))
                    .usingRecursiveComparison()
                    .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .isEqualTo(new MarketThresholds(new BigDecimal("0.01"), 20, new BigDecimal("0.15"),
                            new BigDecimal("0.25")));
        });
    }

    @Test
    void mockProfileUsesOnlyTheRecordedIndex() {
        runner.withPropertyValues("spring.profiles.active=mock").run(context ->
                assertThat(context.getBean(MarketContextProperties.class).indices())
                        .extracting(MarketContextProperties.Index::symbol).containsExactly("SPY"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "marketlens.market-context.indices=",
            "marketlens.market-context.indices[0].symbol=",
            "marketlens.market-context.trend-band=-0.01",
            "marketlens.market-context.volatility.window=1",
            "marketlens.market-context.volatility.low=0",
            "marketlens.market-context.volatility.low=0.3"})   // above high
    void invalidConfigurationFailsStartup(String property) {
        runner.withPropertyValues(property).run(context -> assertThat(context).hasFailed());
    }
}
