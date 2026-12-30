package kz.foodcoop.catalogue;

import java.math.BigDecimal;

public record ProductView(long id, long supplierId, String supplierName, String nameKk, String nameRu, String unit,
                          BigDecimal minOrderQty, BigDecimal retailPrice, BigDecimal socialDiscountPct) {}
