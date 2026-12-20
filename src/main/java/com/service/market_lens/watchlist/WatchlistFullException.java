package com.service.market_lens.watchlist;

/**
 * Adding a ticker would exceed {@code marketlens.watchlist.max-tickers}. Maps to HTTP 409: the list's current state
 * is the conflict; removing a ticker first makes the request succeed.
 */
public class WatchlistFullException extends RuntimeException {

    private final int maxTickers;

    public WatchlistFullException(int maxTickers) {
        super("A watchlist holds at most " + maxTickers + " tickers");
        this.maxTickers = maxTickers;
    }

    public int maxTickers() {
        return maxTickers;
    }
}
