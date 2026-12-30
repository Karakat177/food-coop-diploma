package kz.foodcoop.pools;

import java.time.LocalDate;
import java.util.List;

/** The target is reached and every share is paid. */
public record PoolClosed(long poolId, long supplierId, long districtId, String pickupAddress, LocalDate expectedDeliveryDate,
                         List<PoolLine> lines, List<Long> familyIds) {}
