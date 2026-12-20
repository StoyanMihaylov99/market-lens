package com.service.market_lens.watchlist;

import java.util.UUID;

/** No watchlist with this id (never created, or deleted). Maps to HTTP 404. */
public class WatchlistNotFoundException extends RuntimeException {

    private final UUID id;

    public WatchlistNotFoundException(UUID id) {
        super("No watchlist with id " + id);
        this.id = id;
    }

    public UUID id() {
        return id;
    }
}
