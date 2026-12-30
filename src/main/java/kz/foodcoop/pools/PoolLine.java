package kz.foodcoop.pools;

import java.math.BigDecimal;

/** Totals of one product in a closed pool; {@code amount} is what families really paid. */
public record PoolLine(long productId, String nameKk, String nameRu, String unit, BigDecimal qty, BigDecimal unitPrice,
                       BigDecimal amount, BigDecimal retailPrice) {}
