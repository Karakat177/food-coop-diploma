package kz.foodcoop.orders;

import java.math.BigDecimal;

/** Totals for the platform report (FR-31). */
public interface OrdersApi {
    /** {@code familySavings}: average retail price minus what families paid, over delivered orders. */
    record Totals(long deliveredOrders, BigDecimal paidByFamilies, BigDecimal familySavings) {}

    Totals totals();
}
