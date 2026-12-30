package kz.foodcoop.payments;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/** What the Pools module needs from payments. Call it while holding the lock of the pool. */
public interface PaymentApi {
    PaymentView create(long participationId, long poolId, long payerId, BigDecimal amount);

    /** A paid share is refunded, an unpaid QR code stops working (FR-21). */
    void cancelOrRefund(long participationId);

    Map<Long, PaymentView> byParticipations(Collection<Long> participationIds);
}
