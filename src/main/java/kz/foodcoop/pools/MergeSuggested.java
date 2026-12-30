package kz.foodcoop.pools;

/** FR-16: tells {@code userId} that {@code otherPoolId} of the same supplier is collecting nearby. */
public record MergeSuggested(long userId, long poolId, long otherPoolId) {}
