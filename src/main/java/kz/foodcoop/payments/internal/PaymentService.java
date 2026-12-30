package kz.foodcoop.payments.internal;

import kz.foodcoop.payments.PaymentApi;
import kz.foodcoop.payments.PaymentConfirmed;
import kz.foodcoop.payments.PaymentView;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.Locks;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
class PaymentService implements PaymentApi {
    enum WebhookResult { ACCEPTED, DUPLICATE, REFUNDED }

    private final PaymentRepository payments;
    private final PaymentProvider provider;
    private final Locks locks;
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    /** FR-17: a personal QR code with the exact share. */
    @Override
    public PaymentView create(long participationId, long poolId, long payerId, BigDecimal amount) {
        var qr = provider.createQr(amount);
        var p = new Payment();
        p.setParticipationId(participationId);
        p.setPoolId(poolId);
        p.setPayerId(payerId);
        p.setAmount(amount);
        p.setStatus(Payment.Status.PENDING);
        p.setProviderRef(qr.providerRef());
        p.setQrPayload(qr.payload());
        p.setCreatedAt(clock.instant());
        return view(payments.save(p));
    }

    @Override
    public void cancelOrRefund(long participationId) {
        Payment p = payments.findByParticipationId(participationId).orElseThrow(ApiException::notFound);
        switch (p.getStatus()) {
            case PAID -> refund(p);
            case PENDING -> p.setStatus(Payment.Status.CANCELLED);
            case CANCELLED, REFUNDED -> { }
        }
    }

    private void refund(Payment p) {
        provider.refund(p.getProviderRef(), p.getAmount());
        p.setStatus(Payment.Status.REFUNDED);
        p.setRefundedAt(clock.instant());
    }

    /**
     * FR-18, NFR-06. Repeating the same event, or sending another event for a paid QR code, changes nothing.
     * The pool is locked first, in the same order as in the Pools module, so the two cannot deadlock.
     */
    public WebhookResult confirm(String idempotencyKey, String providerRef, BigDecimal amount) {
        long poolId = payments.poolIdOf(providerRef).orElseThrow(ApiException::notFound);
        locks.lock("pool", poolId);
        Payment p = payments.findByProviderRef(providerRef).orElseThrow();
        if (p.getAmount().compareTo(amount) != 0) throw ApiException.badRequest("PAYMENT_AMOUNT");
        int fresh = jdbc.sql("INSERT INTO payments.webhook_event (idempotency_key, provider_ref) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(idempotencyKey, providerRef).update();
        if (fresh == 0) return WebhookResult.DUPLICATE;
        switch (p.getStatus()) {
            case PENDING -> {
                p.setStatus(Payment.Status.PAID);
                p.setPaidAt(clock.instant());
                payments.flush();
                events.publishEvent(new PaymentConfirmed(p.getParticipationId(), poolId));
                return WebhookResult.ACCEPTED;
            }
            case CANCELLED -> { // the money came after the place in the pool was released: give it back
                p.setPaidAt(clock.instant());
                refund(p);
                return WebhookResult.REFUNDED;
            }
            default -> { return WebhookResult.DUPLICATE; }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, PaymentView> byParticipations(Collection<Long> ids) {
        return payments.findByParticipationIdIn(ids).stream().collect(Collectors.toMap(Payment::getParticipationId, PaymentService::view));
    }

    private static PaymentView view(Payment p) {
        return new PaymentView(p.getId(), p.getAmount(), p.getStatus().name(), p.getProviderRef(), p.getQrPayload());
    }
}
