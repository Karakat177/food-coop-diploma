package kz.foodcoop.pools.internal;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Splits the price of a pool line between families in whole tenge (FR-12, NFR-07).
 *
 * <p>Rule: gross share = money not yet assigned × family's quantity ÷ quantity not yet assigned.
 * Every share takes its own rounding out of what is left, so the last family gets exactly the rest and the
 * sum always equals the line total. A share never changes after it has been calculated, which is necessary
 * because families pay when they join.
 *
 * <p>Example (T4): 10 000 ₸ for three equal parts → 3 333 + 3 334 + 3 333.
 */
final class ShareCalculator {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private ShareCalculator() {}

    static BigDecimal lineTotal(BigDecimal unitPrice, BigDecimal targetQty) {
        return unitPrice.multiply(targetQty).setScale(0, RoundingMode.HALF_UP);
    }

    static BigDecimal grossShare(BigDecimal remainingAmount, BigDecimal remainingQty, BigDecimal qty) {
        if (qty.signum() <= 0 || qty.compareTo(remainingQty) > 0) throw new IllegalArgumentException("qty must be in (0, remaining]");
        return remainingAmount.multiply(qty).divide(remainingQty, 0, RoundingMode.HALF_UP);
    }

    /** FR-34: the supplier pays for the social discount, so it also lowers the supplier's total. */
    static BigDecimal discount(BigDecimal gross, BigDecimal pct) {
        return gross.multiply(pct).divide(HUNDRED, 0, RoundingMode.HALF_UP);
    }
}
