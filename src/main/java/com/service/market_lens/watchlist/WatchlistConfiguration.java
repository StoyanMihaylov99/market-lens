package com.service.market_lens.watchlist;

import com.service.market_lens.analysis.AnalysisService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronTrigger;

import java.time.Clock;

/** Spring wiring for the watchlist feature. */
@Configuration(proxyBeanMethods = false)
class WatchlistConfiguration {

    /**
     * The scheduled run, registered with the cron trigger from {@link WatchlistProperties} (so the expression is
     * validated at startup with the other settings). Off with {@code marketlens.watchlist.schedule.enabled=false}.
     * Spring's scheduler has one thread by default, so a run never overlaps the previous one.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty("marketlens.watchlist.schedule.enabled")
    static class Scheduling implements SchedulingConfigurer {

        private final ScheduledWatchlistAnalysis job;
        private final WatchlistProperties.Schedule schedule;

        Scheduling(ScheduledWatchlistAnalysis job, WatchlistProperties properties) {
            this.job = job;
            this.schedule = properties.schedule();
        }

        @Override
        public void configureTasks(ScheduledTaskRegistrar registrar) {
            registrar.addCronTask(new CronTask(job::run, new CronTrigger(schedule.cron(), schedule.zone())));
        }
    }

    @Bean
    ScheduledWatchlistAnalysis scheduledWatchlistAnalysis(WatchlistService watchlists, AnalysisService analysis,
                                                          Clock clock) {
        return new ScheduledWatchlistAnalysis(watchlists, analysis, clock);
    }
}
