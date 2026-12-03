package com.service.market_lens.analysis;

import com.service.market_lens.analysis.scoring.ScoringTestData;
import com.service.market_lens.metrics.EarningsThresholds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class EarningsPropertiesTest {

    @Configuration
    @EnableConfigurationProperties({EarningsProperties.class, MarketContextProperties.class})
    static class Config {
    }

    /** Loads the real application.yaml and the scoring.yaml it imports. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Config.class, AnalysisConfiguration.class);

    @Test
    void scoringYamlDefaultsMatchTestData() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(EarningsThresholds.class))
                    .usingRecursiveComparison()
                    .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                    .isEqualTo(ScoringTestData.EARNINGS);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "marketlens.earnings.surprise-band=0",
            "marketlens.earnings.margin-swing=-0.05",
            "marketlens.earnings.growth-change=2",
            "marketlens.earnings.surprise-band="})
    void invalidConfigurationFailsStartup(String property) {
        runner.withPropertyValues(property).run(context -> assertThat(context).hasFailed());
    }
}
