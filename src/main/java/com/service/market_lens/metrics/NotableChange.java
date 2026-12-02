package com.service.market_lens.metrics;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Something that changed noticeably between the two latest quarters. Carries the numbers, not prose:
 * wording and percentage formatting happen in the prompt or UI.
 *
 * @param previous the value for the previous quarter (unit depends on {@code type})
 * @param latest   the value for the latest quarter
 */
public record NotableChange(Type type, BigDecimal previous, BigDecimal latest) {

    public enum Type {
        /** Net margin (fraction) rose by at least the configured swing. */
        NET_MARGIN_UP,
        /** Net margin (fraction) fell by at least the configured swing. */
        NET_MARGIN_DOWN,
        /** Net income (money) went from ≤ 0 to > 0. */
        NET_INCOME_TURNED_POSITIVE,
        /** Net income (money) went from > 0 to ≤ 0. */
        NET_INCOME_TURNED_NEGATIVE,
        /** Year-over-year revenue growth (fraction) is higher than a quarter earlier by at least the configured change. */
        REVENUE_GROWTH_ACCELERATED,
        /** Year-over-year revenue growth (fraction) is lower than a quarter earlier by at least the configured change. */
        REVENUE_GROWTH_DECELERATED
    }

    public NotableChange {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(latest, "latest");
    }
}
