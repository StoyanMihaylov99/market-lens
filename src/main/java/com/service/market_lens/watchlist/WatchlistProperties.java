package com.service.market_lens.watchlist;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.scheduling.support.CronExpression;

import java.time.ZoneId;
import java.util.Objects;

/**
 * Watchlist settings ({@code marketlens.watchlist}).
 *
 * @param maxTickers most tickers one watchlist holds. Each scheduled ticker costs provider requests (7 for an
 *                   uncached company on Alpha Vantage, whose free tier allows 25 a day) and an LLM call.
 * @param schedule   when the watched tickers are analysed
 */
@ConfigurationProperties("marketlens.watchlist")
record WatchlistProperties(int maxTickers, Schedule schedule) {

    WatchlistProperties {
        if (maxTickers < 1) {
            throw new IllegalArgumentException("marketlens.watchlist.max-tickers must be at least 1, was " + maxTickers);
        }
        Objects.requireNonNull(schedule, "set marketlens.watchlist.schedule");
    }

    /**
     * @param enabled {@code false} = no scheduled runs (watchlists and history still work)
     * @param cron    Spring cron expression with seconds, e.g. {@code 0 30 17 * * MON-FRI}
     * @param zone    time zone the cron expression is read in, e.g. {@code America/New_York} (the US market's)
     */
    record Schedule(boolean enabled, String cron, ZoneId zone) {

        Schedule {
            Objects.requireNonNull(cron, "set marketlens.watchlist.schedule.cron");
            Objects.requireNonNull(zone, "set marketlens.watchlist.schedule.zone");
            if (!CronExpression.isValidExpression(cron)) {
                throw new IllegalArgumentException("marketlens.watchlist.schedule.cron is not a valid cron expression: "
                        + cron);
            }
        }
    }
}
