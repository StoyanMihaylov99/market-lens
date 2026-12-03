package com.service.market_lens.analysis;

import com.service.market_lens.metrics.EarningsThresholds;
import com.service.market_lens.metrics.MarketThresholds;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring for the analysis feature. */
@Configuration(proxyBeanMethods = false)
class AnalysisConfiguration {

    /** One instance shared by the earnings comparison and the EPS surprise scoring rule, so "beat" means the same in both. */
    @Bean
    EarningsThresholds earningsThresholds(EarningsProperties properties) {
        return properties.toThresholds();
    }

    /** Fails startup when the thresholds contradict each other (e.g. low volatility above high). */
    @Bean
    MarketThresholds marketThresholds(MarketContextProperties properties) {
        return properties.toThresholds();
    }
}
