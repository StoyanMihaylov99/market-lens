package com.service.market_lens.analysis;

import com.service.market_lens.metrics.MarketThresholds;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.util.List;

/**
 * Market context settings ({@code marketlens.market-context.*}, defaults in {@code market-context.yaml}).
 *
 * @param indices    indices to report, in display order; symbols are the <b>provider's</b> (Alpha Vantage free tier:
 *                   ETF proxies such as {@code SPY}, because real index symbols are premium). Each costs provider calls
 * @param trendBand  see {@link MarketThresholds#trendBand()}
 * @param volatility volatility window and level thresholds
 */
@Validated
@ConfigurationProperties(prefix = "marketlens.market-context")
record MarketContextProperties(
        @NotEmpty List<@Valid @NotNull Index> indices,
        @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal trendBand,
        @NotNull @Valid Volatility volatility) {

    /**
     * @param symbol provider symbol
     * @param name   display name; {@code null} uses the provider's (Alpha Vantage gives none)
     */
    record Index(@NotBlank String symbol, @Nullable String name) {
    }

    /**
     * @param window number of daily returns (needs window + 1 closes; the Alpha Vantage free tier has 100)
     * @param low    annualized volatility below this → LOW
     * @param high   at or above this → HIGH; must be above {@code low}
     */
    record Volatility(
            @Min(2) int window,
            @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("5") BigDecimal low,
            @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("5") BigDecimal high) {
    }

    MarketThresholds toThresholds() {
        return new MarketThresholds(trendBand, volatility.window(), volatility.low(), volatility.high());
    }
}
