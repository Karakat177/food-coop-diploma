package kz.foodcoop.pools;

/** What the Orders module needs from pools. */
public interface PoolApi {
    void markDelivered(long poolId);

    /** True if this family has already received its goods from the pool. */
    boolean hasCollected(long poolId, long familyId);
}
