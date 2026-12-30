package kz.foodcoop.foodsharing;

import java.math.BigDecimal;

/** Totals for the platform report (FR-31). */
public interface SharingApi {
    record Totals(long collectedReservations, BigDecimal rescuedKg, BigDecimal familySavings) {}

    Totals totals();
}
