package com.service.market_lens.watchlist;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A named list of tickers that the schedule analyses ({@link ScheduledWatchlistAnalysis}). A detached snapshot:
 * changes go through {@link WatchlistService}.
 *
 * @param tickers sorted by ticker
 */
public record Watchlist(UUID id, String name, Instant createdAt, List<WatchedTicker> tickers) {

    public Watchlist {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(createdAt, "createdAt");
        tickers = List.copyOf(tickers);
    }

    /** A ticker on a watchlist, normalised (upper case), and when it was added. */
    public record WatchedTicker(String ticker, Instant addedAt) {

        public WatchedTicker {
            Objects.requireNonNull(ticker, "ticker");
            Objects.requireNonNull(addedAt, "addedAt");
        }
    }
}
