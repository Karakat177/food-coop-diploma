package kz.foodcoop.pools;

import java.util.List;

public record PoolDelivered(long poolId, String pickupAddress, List<Long> familyIds) {}
