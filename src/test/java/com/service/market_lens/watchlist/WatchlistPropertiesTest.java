package com.service.market_lens.watchlist;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class WatchlistPropertiesTest {

    @Configuration
    @EnableConfigurationProperties(WatchlistProperties.class)
    static class Config {
    }

    /** Loads the real application.yaml. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Config.class);

    @Test
    void defaultsFromApplicationYaml() {
        runner.run(context -> {
            WatchlistProperties properties = context.getBean(WatchlistProperties.class);
            assertThat(properties.maxTickers()).isEqualTo(25);
            assertThat(properties.schedule().enabled()).isTrue();
            assertThat(properties.schedule().cron()).isEqualTo("0 30 17 * * MON-FRI");
            assertThat(properties.schedule().zone()).isEqualTo(ZoneId.of("America/New_York"));
        });
    }

    @Test
    void anInvalidCronExpressionFailsStartup() {
        runner.withPropertyValues("marketlens.watchlist.schedule.cron=30 17 * * MON-FRI") // 5 fields: no seconds
                .run(context -> assertThat(context).getFailure().rootCause()
                        .hasMessageContaining("not a valid cron expression"));
    }

    @Test
    void anUnknownZoneFailsStartup() {
        runner.withPropertyValues("marketlens.watchlist.schedule.zone=Mars/Olympus")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void maxTickersMustBePositive() {
        runner.withPropertyValues("marketlens.watchlist.max-tickers=0")
                .run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining("at least 1"));
    }
}
