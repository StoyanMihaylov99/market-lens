package com.service.market_lens.api;

import com.service.market_lens.watchlist.Watchlist;
import com.service.market_lens.watchlist.WatchlistFullException;
import com.service.market_lens.watchlist.WatchlistNotFoundException;
import com.service.market_lens.watchlist.WatchlistService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.TransactionSystemException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Web layer only (@WebMvcTest): controller + ApiExceptionHandler, service mocked. */
@WebMvcTest(WatchlistController.class)
class WatchlistControllerTest {

    private static final String LISTS = "/api/v1/watchlists";
    private static final UUID ID = UUID.fromString("0b6f8a52-3c1e-4a8e-9d55-5a4f1c2e7b90");
    private static final Instant CREATED = Instant.parse("2026-12-18T10:00:00Z");

    @Autowired
    MockMvcTester mvc;

    @MockitoBean
    WatchlistService service;

    private static Watchlist watchlist(String... tickers) {
        return new Watchlist(ID, "Tech", CREATED, Arrays.stream(tickers)
                .map(t -> new Watchlist.WatchedTicker(t, CREATED.plusSeconds(5)))
                .toList());
    }

    @Test
    void createReturns201WithLocationAndTheEmptyList() {
        when(service.create("Tech")).thenReturn(watchlist());

        assertThat(mvc.post().uri(LISTS).contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Tech\"}"))
                .hasStatus(201)
                .hasHeader("Location", "http://localhost" + LISTS + "/" + ID)
                .bodyJson()
                .hasPathSatisfying("$.id", v -> v.assertThat().isEqualTo(ID.toString()))
                .hasPathSatisfying("$.name", v -> v.assertThat().isEqualTo("Tech"))
                .hasPathSatisfying("$.createdAt", v -> v.assertThat().isEqualTo("2026-12-18T10:00:00Z"))
                .hasPathSatisfying("$.tickers", v -> v.assertThat().asArray().isEmpty());
    }

    @Test
    void createRejectsAMissingBlankOrTooLongName() {
        for (String body : List.of("{}", "{\"name\": \"  \"}", "{\"name\": \"" + "x".repeat(101) + "\"}", "not json")) {
            assertThat(mvc.post().uri(LISTS).contentType(MediaType.APPLICATION_JSON).content(body))
                    .as(body).hasStatus(400).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
        verify(service, never()).create(anyString());
    }

    @Test
    void listsEveryWatchlist() {
        when(service.findAll()).thenReturn(List.of(watchlist("AAPL", "MSFT")));

        assertThat(mvc.get().uri(LISTS))
                .hasStatusOk()
                .bodyJson()
                .hasPathSatisfying("$.length()", v -> v.assertThat().asNumber().isEqualTo(1))
                .hasPathSatisfying("$[0].tickers[1].ticker", v -> v.assertThat().isEqualTo("MSFT"))
                .hasPathSatisfying("$[0].tickers[1].addedAt", v -> v.assertThat().isEqualTo("2026-12-18T10:00:05Z"));
    }

    @Test
    void getsOneWatchlistOr404() {
        when(service.get(ID)).thenReturn(watchlist("AAPL"));
        UUID unknown = UUID.randomUUID();
        when(service.get(unknown)).thenThrow(new WatchlistNotFoundException(unknown));

        assertThat(mvc.get().uri(LISTS + "/{id}", ID)).hasStatusOk()
                .bodyJson().hasPathSatisfying("$.tickers[0].ticker", v -> v.assertThat().isEqualTo("AAPL"));
        assertThat(mvc.get().uri(LISTS + "/{id}", unknown)).hasStatus(404)
                .bodyJson().hasPathSatisfying("$.title", v -> v.assertThat().isEqualTo("Watchlist not found"));
    }

    @Test
    void anIdThatIsNotAUuidIs400() {
        assertThat(mvc.get().uri(LISTS + "/{id}", "tech")).hasStatus(400);
        verify(service, never()).get(any());
    }

    @Test
    void deleteReturns204() {
        assertThat(mvc.delete().uri(LISTS + "/{id}", ID)).hasStatus(204);
        verify(service).delete(ID);
    }

    @Test
    void addTickerNormalisesItAndReturnsTheList() {
        when(service.addTicker(ID, "BRK.B")).thenReturn(watchlist("BRK.B"));

        assertThat(mvc.put().uri(LISTS + "/{id}/tickers/{ticker}", ID, "brk.b"))
                .hasStatusOk()
                .bodyJson().hasPathSatisfying("$.tickers[0].ticker", v -> v.assertThat().isEqualTo("BRK.B"));
    }

    @Test
    void addTickerRejectsAnInvalidTickerBeforeTheService() {
        assertThat(mvc.put().uri(LISTS + "/{id}/tickers/{ticker}", ID, "AA PL")).hasStatus(400);
        verify(service, never()).addTicker(any(), anyString());
    }

    @Test
    void aFullWatchlistIs409() {
        when(service.addTicker(ID, "MSFT")).thenThrow(new WatchlistFullException(25));

        assertThat(mvc.put().uri(LISTS + "/{id}/tickers/{ticker}", ID, "MSFT"))
                .hasStatus(409)
                .bodyJson().hasPathSatisfying("$.title", v -> v.assertThat().isEqualTo("Watchlist full"));
    }

    @Test
    void removeTickerReturnsTheList() {
        when(service.removeTicker(ID, "AAPL")).thenReturn(watchlist());

        assertThat(mvc.delete().uri(LISTS + "/{id}/tickers/{ticker}", ID, "aapl"))
                .hasStatusOk()
                .bodyJson().hasPathSatisfying("$.tickers", v -> v.assertThat().asArray().isEmpty());
    }

    @Test
    void aBrokenDatabaseConnectionIs503EvenWhenTheRollbackFailsToo() {
        // the server shut down: a pooled connection broke mid-request, so the rollback failed too (HikariCP's
        // closed-connection error has no SQLSTATE), and Spring throws the rollback failure
        when(service.findAll()).thenThrow(new TransactionSystemException("Unable to rollback against JDBC Connection",
                new RuntimeException(new SQLException("Connection is closed"))));
        // the original error of that request: PostgreSQL's admin_shutdown
        when(service.get(ID)).thenThrow(new TransactionSystemException("JDBC exception executing SQL",
                new SQLException("FATAL: terminating connection due to administrator command", "57P01")));
        // no connection at all within the pool's timeout
        UUID other = UUID.randomUUID();
        when(service.get(other)).thenThrow(new DataAccessResourceFailureException("Unable to acquire JDBC Connection"));

        assertThat(mvc.get().uri(LISTS)).hasStatus(503)
                .bodyJson().hasPathSatisfying("$.title", v -> v.assertThat().isEqualTo("Storage unavailable"));
        assertThat(mvc.get().uri(LISTS + "/{id}", ID)).hasStatus(503);
        assertThat(mvc.get().uri(LISTS + "/{id}", other)).hasStatus(503);
    }

    @Test
    void otherDatabaseErrorsAreBugsAnd500() {
        when(service.findAll()).thenThrow(new DataIntegrityViolationException("duplicate key value",
                new SQLException("duplicate key value violates unique constraint", "23505")));

        assertThat(mvc.get().uri(LISTS)).hasStatus(500)
                .bodyJson().hasPathSatisfying("$.detail", v -> v.assertThat().isEqualTo("An unexpected error occurred."));
    }
}
