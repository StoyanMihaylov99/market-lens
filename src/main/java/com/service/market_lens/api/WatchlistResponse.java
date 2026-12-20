package com.service.market_lens.api;

import com.service.market_lens.watchlist.Watchlist;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A watchlist as the API returns it. Field descriptions are the {@link Schema} annotations (they appear in the OpenAPI
 * document).
 */
public record WatchlistResponse(
        @Schema(description = "Use it in the watchlist URLs") UUID id,
        @Schema(example = "Tech") String name,
        Instant createdAt,
        @Schema(description = "Sorted by ticker; every one is analysed by the schedule") List<Ticker> tickers) {

    @Schema(name = "WatchlistTicker")
    public record Ticker(@Schema(example = "AAPL") String ticker, Instant addedAt) {
    }

    static WatchlistResponse from(Watchlist watchlist) {
        return new WatchlistResponse(watchlist.id(), watchlist.name(), watchlist.createdAt(), watchlist.tickers().stream()
                .map(t -> new Ticker(t.ticker(), t.addedAt()))
                .toList());
    }
}
