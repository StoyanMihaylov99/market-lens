package com.service.market_lens.watchlist;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.ListCrudRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface WatchlistRepository extends ListCrudRepository<WatchlistEntity, UUID> {

    /**
     * The list, locked ({@code select … for update}) until the transaction ends: concurrent changes to one list run
     * one after the other, so each sees the tickers the previous one committed.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Watchlist w where w.id = :id")
    Optional<WatchlistEntity> findByIdForUpdate(UUID id);

    /** Every list with its tickers in one query (no N+1), oldest list first. */
    @Query("select distinct w from Watchlist w left join fetch w.tickers order by w.createdAt, w.id")
    List<WatchlistEntity> findAllWithTickers();

    /** Every ticker on any list, once, sorted: what the schedule analyses. */
    @Query(value = "select distinct ticker from watchlist_ticker order by ticker", nativeQuery = true)
    List<String> findDistinctTickers();
}
