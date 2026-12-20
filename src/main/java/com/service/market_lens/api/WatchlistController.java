package com.service.market_lens.api;

import com.service.market_lens.marketdata.Tickers;
import com.service.market_lens.watchlist.Watchlist;
import com.service.market_lens.watchlist.WatchlistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static com.service.market_lens.api.ApiDocs.*;

/**
 * Watchlists: named lists of tickers that the schedule analyses. Lives in {@code api/} like the other controllers
 * (CONTEXT.md, package rule 1); the feature itself is {@code watchlist/}.
 */
@RestController
@RequestMapping("/api/v1/watchlists")
@Tag(name = "Watchlists", description = "Tickers analysed on a schedule; results in the analysis history")
class WatchlistController {

    private final WatchlistService watchlists;

    WatchlistController(WatchlistService watchlists) {
        this.watchlists = watchlists;
    }

    @PostMapping
    @Operation(summary = "Create a watchlist",
            description = "An empty list; add tickers with `PUT /api/v1/watchlists/{id}/tickers/{ticker}`.")
    @ApiResponse(responseCode = "201", description = "Created; `Location` is the new watchlist's URL",
            headers = @Header(name = HttpHeaders.LOCATION, description = "URL of the new watchlist",
                    schema = @Schema(type = "string", format = "uri")),
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = WatchlistResponse.class),
                    examples = @ExampleObject(name = "Tech", ref = EXAMPLE_WATCHLIST)))
    @ApiResponse(responseCode = "400", description = "Missing, blank or too long `name`, or not JSON",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "invalid request", ref = EXAMPLE_INVALID_REQUEST)))
    @ApiResponse(responseCode = "503", description = "Database unavailable",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "storage unavailable", ref = EXAMPLE_STORAGE_UNAVAILABLE)))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    ResponseEntity<WatchlistResponse> create(@Valid @RequestBody CreateWatchlistRequest request) {
        Watchlist watchlist = watchlists.create(request.name());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(watchlist.id()).toUri();
        return ResponseEntity.created(location).body(WatchlistResponse.from(watchlist));
    }

    @GetMapping
    @Operation(summary = "All watchlists", description = "Oldest first, each with its tickers.")
    @ApiResponse(responseCode = "200", description = "Every watchlist; empty when none was created",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    array = @ArraySchema(schema = @Schema(implementation = WatchlistResponse.class)),
                    examples = @ExampleObject(name = "one watchlist", ref = EXAMPLE_WATCHLISTS)))
    @ApiResponse(responseCode = "503", description = "Database unavailable",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "storage unavailable", ref = EXAMPLE_STORAGE_UNAVAILABLE)))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    List<WatchlistResponse> findAll() {
        return watchlists.findAll().stream().map(WatchlistResponse::from).toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "One watchlist")
    @ApiResponse(responseCode = "200", description = "The watchlist",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = WatchlistResponse.class),
                    examples = @ExampleObject(name = "Tech", ref = EXAMPLE_WATCHLIST)))
    @ApiResponse(responseCode = "400", description = "`id` is not a UUID",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "invalid request", ref = EXAMPLE_INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "No watchlist with this id",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "watchlist not found", ref = EXAMPLE_WATCHLIST_NOT_FOUND)))
    @ApiResponse(responseCode = "503", description = "Database unavailable",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "storage unavailable", ref = EXAMPLE_STORAGE_UNAVAILABLE)))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    WatchlistResponse get(@Parameter(description = WATCHLIST_ID_DESCRIPTION) @PathVariable UUID id) {
        return WatchlistResponse.from(watchlists.get(id));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a watchlist",
            description = "Its tickers are no longer analysed by the schedule (unless on another list). The "
                    + "analysis history is kept.")
    @ApiResponse(responseCode = "204", description = "Deleted")
    @ApiResponse(responseCode = "400", description = "`id` is not a UUID",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "invalid request", ref = EXAMPLE_INVALID_REQUEST)))
    @ApiResponse(responseCode = "404", description = "No watchlist with this id",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "watchlist not found", ref = EXAMPLE_WATCHLIST_NOT_FOUND)))
    @ApiResponse(responseCode = "503", description = "Database unavailable",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "storage unavailable", ref = EXAMPLE_STORAGE_UNAVAILABLE)))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    ResponseEntity<Void> delete(@Parameter(description = WATCHLIST_ID_DESCRIPTION) @PathVariable UUID id) {
        watchlists.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** {@code PUT}: the request names the end state (the ticker is on the list), so repeating it changes nothing. */
    @PutMapping("/{id}/tickers/{ticker}")
    @Operation(summary = "Add a ticker",
            description = """
                    Idempotent: adding a ticker that is already on the list changes nothing (its `addedAt` stays). \
                    The ticker is not looked up at the provider (that would cost a request); an unknown one fails \
                    in the scheduled run and is skipped. At most `marketlens.watchlist.max-tickers` (default 25) \
                    per list.""")
    @ApiResponse(responseCode = "200", description = "The watchlist with the ticker",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = WatchlistResponse.class),
                    examples = @ExampleObject(name = "Tech", ref = EXAMPLE_WATCHLIST)))
    @ApiResponse(responseCode = "400", description = "Invalid ticker format, or `id` is not a UUID",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "invalid ticker", ref = EXAMPLE_INVALID_TICKER)))
    @ApiResponse(responseCode = "404", description = "No watchlist with this id",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "watchlist not found", ref = EXAMPLE_WATCHLIST_NOT_FOUND)))
    @ApiResponse(responseCode = "409", description = "The watchlist is full",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "watchlist full", ref = EXAMPLE_WATCHLIST_FULL)))
    @ApiResponse(responseCode = "503", description = "Database unavailable",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "storage unavailable", ref = EXAMPLE_STORAGE_UNAVAILABLE)))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    WatchlistResponse addTicker(@Parameter(description = WATCHLIST_ID_DESCRIPTION) @PathVariable UUID id,
                                @Parameter(description = TICKER_DESCRIPTION, example = "AAPL")
                                @PathVariable @Pattern(regexp = Tickers.PATTERN) String ticker) {
        return WatchlistResponse.from(watchlists.addTicker(id, Tickers.normalize(ticker)));
    }

    @DeleteMapping("/{id}/tickers/{ticker}")
    @Operation(summary = "Remove a ticker",
            description = "Idempotent: removing a ticker that is not on the list changes nothing. The analysis "
                    + "history is kept.")
    @ApiResponse(responseCode = "200", description = "The watchlist without the ticker",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = WatchlistResponse.class),
                    examples = @ExampleObject(name = "Tech", ref = EXAMPLE_WATCHLIST)))
    @ApiResponse(responseCode = "400", description = "Invalid ticker format, or `id` is not a UUID",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "invalid ticker", ref = EXAMPLE_INVALID_TICKER)))
    @ApiResponse(responseCode = "404", description = "No watchlist with this id",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "watchlist not found", ref = EXAMPLE_WATCHLIST_NOT_FOUND)))
    @ApiResponse(responseCode = "503", description = "Database unavailable",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "storage unavailable", ref = EXAMPLE_STORAGE_UNAVAILABLE)))
    @ApiResponse(responseCode = "500", description = "Unexpected error",
            content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ProblemDetail.class),
                    examples = @ExampleObject(name = "internal error", ref = EXAMPLE_INTERNAL_ERROR)))
    WatchlistResponse removeTicker(@Parameter(description = WATCHLIST_ID_DESCRIPTION) @PathVariable UUID id,
                                   @Parameter(description = TICKER_DESCRIPTION, example = "AAPL")
                                   @PathVariable @Pattern(regexp = Tickers.PATTERN) String ticker) {
        return WatchlistResponse.from(watchlists.removeTicker(id, Tickers.normalize(ticker)));
    }
}
