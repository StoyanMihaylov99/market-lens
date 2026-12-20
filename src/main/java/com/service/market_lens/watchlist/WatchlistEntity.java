package com.service.market_lens.watchlist;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Rows of {@code watchlist} and {@code watchlist_ticker} (schema: {@code db/migration}). Stays inside the package:
 * everything else sees the {@link Watchlist} snapshot. The tickers are a map ticker → when it was added, so a ticker
 * is on a list at most once (the table's primary key says the same).
 */
@Entity(name = "Watchlist")
@Table(name = "watchlist")
class WatchlistEntity {

    @Id
    @GeneratedValue
    private @Nullable UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @ElementCollection
    @CollectionTable(name = "watchlist_ticker", joinColumns = @JoinColumn(name = "watchlist_id"))
    @MapKeyColumn(name = "ticker", length = 12)
    @Column(name = "added_at", nullable = false)
    private Map<String, Instant> tickers = new HashMap<>();

    /** For JPA only. */
    protected WatchlistEntity() {
    }

    WatchlistEntity(String name, Instant createdAt) {
        this.name = name;
        this.createdAt = createdAt;
    }

    int size() {
        return tickers.size();
    }

    boolean contains(String ticker) {
        return tickers.containsKey(ticker);
    }

    /** Adds the ticker unless it is already there (then its original {@code addedAt} stays). */
    void add(String ticker, Instant addedAt) {
        tickers.putIfAbsent(ticker, addedAt);
    }

    void remove(String ticker) {
        tickers.remove(ticker);
    }

    /** Must run inside a transaction: the tickers load lazily. */
    Watchlist toWatchlist() {
        if (id == null) {
            throw new IllegalStateException("Watchlist not saved yet");
        }
        return new Watchlist(id, name, createdAt, tickers.entrySet().stream()
                .map(e -> new Watchlist.WatchedTicker(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(Watchlist.WatchedTicker::ticker))
                .toList());
    }
}
