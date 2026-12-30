package kz.foodcoop.pools;

import java.util.List;

public record PoolCancelled(long poolId, long createdBy, List<Long> familyIds) {}
