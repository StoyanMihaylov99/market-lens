package com.service.market_lens.watchlist;

import com.service.market_lens.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The service on the real schema: PostgreSQL in a container, migrated by Flyway, Hibernate validating the mapping.
 * Each test runs in a rolled-back transaction ({@code @DataJpaTest}).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestDatabase.class, WatchlistService.class, WatchlistServiceIT.Config.class})
@Testcontainers(disabledWithoutDocker = true)
class WatchlistServiceIT {

    private static final Instant START = Instant.parse("2026-12-18T10:00:00Z");

    /** A clock the test moves forward. */
    static final class TestClock extends Clock {
        Instant now = START;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        TestClock clock() {
            return new TestClock();
        }

        @Bean
        WatchlistProperties watchlistProperties() {
            return new WatchlistProperties(3,
                    new WatchlistProperties.Schedule(false, "0 30 17 * * MON-FRI", ZoneId.of("America/New_York")));
        }
    }

    @Autowired
    WatchlistService service;

    @Autowired
    TestClock clock;

    @Autowired
    TestEntityManager entityManager;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void resetClockAndStartEmpty() {
        clock.now = START; // the clock bean lives as long as the cached context, across tests
        // The container is shared: tests that ran earlier (e.g. WatchlistIT) committed their lists. Deleted inside this
        // test's transaction, so they come back on rollback.
        jdbc.sql("delete from watchlist").update();
    }

    private void later() {
        clock.now = clock.now.plus(Duration.ofMinutes(1));
    }

    @Test
    void flywayCreatedTheSchema() {
        assertThat(jdbc.sql("select version from flyway_schema_history where success").query(String.class).list())
                .containsExactly("1");
    }

    @Test
    void createsAnEmptyListWithTheNameStripped() {
        Watchlist created = service.create("  Tech ");

        assertThat(created.name()).isEqualTo("Tech");
        assertThat(created.createdAt()).isEqualTo(START);
        assertThat(created.tickers()).isEmpty();
        assertThat(service.get(created.id())).isEqualTo(created);
    }

    @Test
    void tickersAreSortedAndKeepTheirFirstAddedAt() {
        UUID id = service.create("Tech").id();
        service.addTicker(id, "MSFT");
        later();
        service.addTicker(id, "AAPL");
        later();
        service.addTicker(id, "MSFT"); // again: no change

        entityManager.flush();
        entityManager.clear(); // read back from the database, not the persistence context
        assertThat(service.get(id).tickers()).containsExactly(
                new Watchlist.WatchedTicker("AAPL", START.plus(Duration.ofMinutes(1))),
                new Watchlist.WatchedTicker("MSFT", START));
    }

    @Test
    void aFullListRejectsNewTickersButNotOnesAlreadyOnIt() {
        UUID id = service.create("Tech").id();
        service.addTicker(id, "AAPL");
        service.addTicker(id, "MSFT");
        service.addTicker(id, "PLUG");

        assertThatThrownBy(() -> service.addTicker(id, "TSLA"))
                .isInstanceOfSatisfying(WatchlistFullException.class, e -> assertThat(e.maxTickers()).isEqualTo(3));
        assertThat(service.addTicker(id, "AAPL").tickers()).hasSize(3);
        service.removeTicker(id, "PLUG");
        assertThat(service.addTicker(id, "TSLA").tickers()).extracting(Watchlist.WatchedTicker::ticker)
                .containsExactly("AAPL", "MSFT", "TSLA");
    }

    @Test
    void removingATickerThatIsNotThereChangesNothing() {
        UUID id = service.create("Tech").id();
        service.addTicker(id, "AAPL");

        assertThat(service.removeTicker(id, "MSFT").tickers()).extracting(Watchlist.WatchedTicker::ticker)
                .containsExactly("AAPL");
    }

    @Test
    void deletingAListDeletesItsTickers() {
        UUID id = service.create("Tech").id();
        service.addTicker(id, "AAPL");
        entityManager.flush();

        service.delete(id);
        entityManager.flush();

        assertThat(jdbc.sql("select count(*) from watchlist_ticker").query(Long.class).single()).isZero();
        assertThatThrownBy(() -> service.get(id)).isInstanceOf(WatchlistNotFoundException.class);
    }

    @Test
    void unknownIdsAreNotFound() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.get(unknown)).isInstanceOfSatisfying(WatchlistNotFoundException.class,
                e -> assertThat(e.id()).isEqualTo(unknown));
        assertThatThrownBy(() -> service.delete(unknown)).isInstanceOf(WatchlistNotFoundException.class);
        assertThatThrownBy(() -> service.addTicker(unknown, "AAPL")).isInstanceOf(WatchlistNotFoundException.class);
        assertThatThrownBy(() -> service.removeTicker(unknown, "AAPL")).isInstanceOf(WatchlistNotFoundException.class);
    }

    @Test
    void findAllReturnsEveryListOldestFirstWithItsTickers() {
        UUID tech = service.create("Tech").id();
        later();
        UUID energy = service.create("Energy").id();
        service.addTicker(tech, "AAPL");
        service.addTicker(tech, "MSFT");
        service.addTicker(energy, "PLUG");
        entityManager.flush();
        entityManager.clear();

        assertThat(service.findAll()).extracting(Watchlist::name, w -> w.tickers().size())
                .containsExactly(tuple("Tech", 2), tuple("Energy", 1));
    }

    @Test
    void watchedTickersAreDistinctAcrossListsAndSorted() {
        UUID tech = service.create("Tech").id();
        UUID favourites = service.create("Favourites").id();
        service.addTicker(tech, "MSFT");
        service.addTicker(tech, "AAPL");
        service.addTicker(favourites, "AAPL");
        service.addTicker(favourites, "PLUG");

        assertThat(service.watchedTickers()).containsExactly("AAPL", "MSFT", "PLUG");
    }
}
