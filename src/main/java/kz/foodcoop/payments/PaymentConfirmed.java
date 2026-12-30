package kz.foodcoop.payments;

/** Published in the transaction that marks the payment as paid. */
public record PaymentConfirmed(long participationId, long poolId) {}
