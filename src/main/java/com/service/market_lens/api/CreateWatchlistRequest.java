package com.service.market_lens.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /api/v1/watchlists}. Tickers are added one by one afterwards. */
public record CreateWatchlistRequest(
        @Schema(description = "Free text; leading and trailing spaces are removed", example = "Tech")
        @NotBlank @Size(max = 100) String name) {
}
