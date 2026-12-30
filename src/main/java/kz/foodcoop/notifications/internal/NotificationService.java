package kz.foodcoop.notifications.internal;

import kz.foodcoop.foodsharing.ReservationExpired;
import kz.foodcoop.pools.MergeSuggested;
import kz.foodcoop.pools.PoolCancelled;
import kz.foodcoop.pools.PoolClosed;
import kz.foodcoop.pools.PoolDelivered;
import kz.foodcoop.users.SocialStatusDecided;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Runs after the main transaction is committed: a problem here never undoes a payment. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.REQUIRES_NEW)
class NotificationService {
    private final JdbcClient jdbc;
    private final MessageSource messages;
    private final PushSender push;

    @TransactionalEventListener
    public void on(PoolClosed e) {
        send(e.familyIds(), "POOL_CLOSED", e.poolId(), String.valueOf(e.poolId()));
        send(List.of(e.supplierId()), "NEW_ORDER", e.poolId(), String.valueOf(e.poolId()));
    }

    @TransactionalEventListener
    public void on(PoolCancelled e) {
        send(Stream.concat(e.familyIds().stream(), Stream.of(e.createdBy())).distinct().toList(), "POOL_CANCELLED", e.poolId(), String.valueOf(e.poolId()));
    }

    @TransactionalEventListener
    public void on(PoolDelivered e) { send(e.familyIds(), "ORDER_READY", e.poolId(), String.valueOf(e.poolId()), e.pickupAddress()); }

    @TransactionalEventListener
    public void on(MergeSuggested e) { send(List.of(e.userId()), "MERGE_SUGGESTED", e.otherPoolId(), String.valueOf(e.poolId()), String.valueOf(e.otherPoolId())); }

    @TransactionalEventListener
    public void on(ReservationExpired e) { send(List.of(e.familyId()), "RESERVATION_EXPIRED", e.reservationId(), e.itemName()); }

    @TransactionalEventListener
    public void on(SocialStatusDecided e) {
        if (e.approved()) send(List.of(e.userId()), "SOCIAL_APPROVED", null);
        else send(List.of(e.userId()), "SOCIAL_REJECTED", null, e.reason());
    }

    private void send(List<Long> userIds, String type, Long refId, Object... args) {
        String kk = messages.getMessage("push." + type, args, Locale.of("kk"));
        String ru = messages.getMessage("push." + type, args, Locale.of("ru"));
        for (long userId : userIds) {
            jdbc.sql("INSERT INTO notifications.notification (user_id, type, text_kk, text_ru, ref_id, created_at) VALUES (:u, :t, :kk, :ru, :ref, now())")
                    .param("u", userId).param("t", type).param("kk", kk).param("ru", ru).param("ref", refId, java.sql.Types.BIGINT).update();
            push.send(userId, kk, ru);
        }
    }
}
