package com.service.market_lens.watchlist;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Watchlists: create, read, delete, add and remove tickers. Tickers arrive validated and normalised by the caller
 * ({@code marketdata.Tickers}); they are not checked against the provider, which would cost requests. An unknown
 * ticker shows up as a failed scheduled analysis instead. Changes lock the list first, so concurrent requests to
 * one list can't overfill it, add a ticker twice or delete it twice.
 */
@Service
@Transactional(readOnly = true)
public class WatchlistService {

    private final WatchlistRepository repository;
    private final Clock clock;
    private final int maxTickers;

    WatchlistService(WatchlistRepository repository, Clock clock, WatchlistProperties properties) {
        this.repository = repository;
        this.clock = clock;
        this.maxTickers = properties.maxTickers();
    }

    @Transactional
    public Watchlist create(String name) {
        Objects.requireNonNull(name, "name");
        return repository.save(new WatchlistEntity(name.strip(), clock.instant())).toWatchlist();
    }

    /** Every watchlist, oldest first. */
    public List<Watchlist> findAll() {
        return repository.findAllWithTickers().stream().map(WatchlistEntity::toWatchlist).toList();
    }

    /** @throws WatchlistNotFoundException when there is no such watchlist */
    public Watchlist get(UUID id) {
        return load(id).toWatchlist();
    }

    /** @throws WatchlistNotFoundException when there is no such watchlist */
    @Transactional
    public void delete(UUID id) {
        repository.delete(loadForUpdate(id));
    }

    /**
     * Adds the ticker; adding one that is already on the list changes nothing.
     *
     * @throws WatchlistNotFoundException when there is no such watchlist
     * @throws WatchlistFullException     when the list already holds {@code marketlens.watchlist.max-tickers}
     */
    @Transactional
    public Watchlist addTicker(UUID id, String ticker) {
        WatchlistEntity watchlist = loadForUpdate(id);
        if (!watchlist.contains(ticker) && watchlist.size() >= maxTickers) {
            throw new WatchlistFullException(maxTickers);
        }
        watchlist.add(ticker, clock.instant());
        return watchlist.toWatchlist();
    }

    /**
     * Removes the ticker; removing one that is not on the list changes nothing.
     *
     * @throws WatchlistNotFoundException when there is no such watchlist
     */
    @Transactional
    public Watchlist removeTicker(UUID id, String ticker) {
        WatchlistEntity watchlist = loadForUpdate(id);
        watchlist.remove(ticker);
        return watchlist.toWatchlist();
    }

    /** Every ticker on any watchlist, once, sorted. */
    public List<String> watchedTickers() {
        return repository.findDistinctTickers();
    }

    private WatchlistEntity load(UUID id) {
        return repository.findById(id).orElseThrow(() -> new WatchlistNotFoundException(id));
    }

    private WatchlistEntity loadForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).orElseThrow(() -> new WatchlistNotFoundException(id));
    }
}
