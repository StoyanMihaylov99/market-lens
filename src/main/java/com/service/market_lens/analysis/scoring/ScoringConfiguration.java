package com.service.market_lens.analysis.scoring;

import com.service.market_lens.metrics.EarningsThresholds;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring only; the scoring logic itself has no Spring dependencies. */
@Configuration(proxyBeanMethods = false)
class ScoringConfiguration {

    @Bean
    ScoringEngine scoringEngine(ScoringProperties properties, EarningsThresholds earningsThresholds) {
        return ScoringEngine.of(properties, earningsThresholds);
    }
}
