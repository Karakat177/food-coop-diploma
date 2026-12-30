package kz.foodcoop.catalogue;

import java.math.BigDecimal;

/** What the Pools module needs from the catalogue. */
public interface CatalogueApi {
    ProductView get(long productId);

    /** FR-07: price per unit when {@code totalQty} is bought together. */
    BigDecimal unitPriceFor(long productId, BigDecimal totalQty);

    /** Takes goods from the supplier's stock when a pool opens; fails if there is not enough. */
    void takeStock(long productId, BigDecimal qty);

    /** Returns goods to stock when a pool is cancelled. */
    void returnStock(long productId, BigDecimal qty);
}
