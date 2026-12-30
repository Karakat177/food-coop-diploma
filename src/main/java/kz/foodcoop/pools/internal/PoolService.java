package kz.foodcoop.pools.internal;

import kz.foodcoop.catalogue.CatalogueApi;
import kz.foodcoop.catalogue.ProductView;
import kz.foodcoop.payments.PaymentApi;
import kz.foodcoop.payments.PaymentConfirmed;
import kz.foodcoop.pools.*;
import kz.foodcoop.shared.*;
import kz.foodcoop.users.UserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static kz.foodcoop.pools.internal.Participation.Status.*;

/**
 * The life of a pool: COLLECTING → CLOSED → DELIVERED, or COLLECTING → CANCELLED.
 * Every change first takes the lock of the pool, so joining, paying, leaving and the deadline never overlap.
 */
@Service
@RequiredArgsConstructor
@Transactional
class PoolService implements PoolApi {
    private static final Set<Participation.Status> ACTIVE = EnumSet.of(AWAITING_PAYMENT, PAID, COLLECTED);

    private final PoolRepository pools;
    private final ParticipationRepository participations;
    private final PickupPointRepository points;
    private final PoolQueries queries;
    private final CatalogueApi catalogue;
    private final PaymentApi payments;
    private final UserApi users;
    private final Locks locks;
    private final Jobs jobs;
    private final ApplicationEventPublisher events;
    private final AppProperties props;
    private final Clock clock;

    record Line(long productId, BigDecimal qty) {}

    /** FR-09. A family (organiser) or the supplier itself opens the pool. */
    public long create(CurrentUser user, List<Line> lines, long pickupPointId, Instant deadline, LocalDate deliveryDate) {
        requireDistinct(lines);
        Instant now = clock.instant();
        deadline = deadline.truncatedTo(ChronoUnit.SECONDS);
        if (!deadline.isAfter(now)) throw ApiException.badRequest("DEADLINE_PAST");
        if (deliveryDate.isBefore(LocalDate.ofInstant(deadline, props.zone()))) throw ApiException.badRequest("DELIVERY_DATE");
        PickupPoint point = points.findById(pickupPointId).filter(PickupPoint::isActive).orElseThrow(ApiException::notFound);

        var pool = new Pool();
        pool.setCreatedBy(user.id());
        pool.setCreatedByRole(user.role());
        pool.setPickupPoint(point);
        pool.setStatus(Pool.Status.COLLECTING);
        pool.setDeadline(deadline);
        pool.setExpectedDeliveryDate(deliveryDate);
        pool.setCreatedAt(now);

        // stock is taken in the order of ids: two pools with the same products cannot deadlock
        for (Line line : lines.stream().sorted(Comparator.comparing(Line::productId)).toList()) {
            ProductView product = catalogue.get(line.productId());
            if (pool.getItems().isEmpty()) {
                pool.setSupplierId(product.supplierId());
                pool.setSupplierName(product.supplierName());
            } else if (pool.getSupplierId() != product.supplierId()) {
                throw ApiException.badRequest("ONE_SUPPLIER");
            }
            if (line.qty().compareTo(product.minOrderQty()) < 0) {
                throw ApiException.badRequest("MIN_ORDER", product.minOrderQty().stripTrailingZeros().toPlainString());
            }
            // the price is fixed for the target quantity, so it cannot change after families have paid
            BigDecimal price = catalogue.unitPriceFor(product.id(), line.qty());
            catalogue.takeStock(product.id(), line.qty());
            pool.getItems().add(newItem(pool, product, line.qty(), price));
        }
        if (user.is(Role.SUPPLIER) && pool.getSupplierId() != user.id()) throw ApiException.forbidden("ACCESS_DENIED");
        if (!users.get(pool.getSupplierId()).active()) throw ApiException.conflict("SUPPLIER_INACTIVE");
        pool.setHandoverUserId(user.is(Role.FAMILY) ? user.id()
                : point.getResponsibleUserId() != null ? point.getResponsibleUserId() : user.id());

        long id = pools.saveAndFlush(pool).getId();
        jobs.runAt(PoolDeadlineJob.class, id, deadline);
        for (var other : queries.mergeCandidates(id)) {
            events.publishEvent(new MergeSuggested(user.id(), id, other.poolId()));
            if (other.createdBy() != user.id()) events.publishEvent(new MergeSuggested(other.createdBy(), other.poolId(), id));
        }
        return id;
    }

    private static PoolItem newItem(Pool pool, ProductView product, BigDecimal qty, BigDecimal price) {
        var item = new PoolItem();
        item.setPool(pool);
        item.setProductId(product.id());
        item.setNameKk(product.nameKk());
        item.setNameRu(product.nameRu());
        item.setUnit(product.unit());
        item.setTargetQty(qty);
        item.setUnitPrice(price);
        item.setLineTotal(ShareCalculator.lineTotal(price, qty));
        item.setRetailPrice(product.retailPrice());
        item.setSocialDiscountPct(product.socialDiscountPct());
        return item;
    }

    /** FR-11, FR-12: reserves the quantity, calculates the share and creates the QR code in one transaction. */
    public long join(long poolId, long familyId, List<Line> lines) {
        requireDistinct(lines);
        Pool pool = lockCollecting(poolId);
        if (participations.existsByPoolIdAndFamilyIdAndStatusIn(poolId, familyId, ACTIVE)) throw ApiException.conflict("ALREADY_JOINED");
        boolean social = users.get(familyId).socialVerified();

        var part = new Participation();
        part.setPoolId(poolId);
        part.setFamilyId(familyId);
        part.setStatus(AWAITING_PAYMENT);
        part.setPickupToken(UUID.randomUUID().toString());
        Instant now = clock.instant();
        part.setCreatedAt(now);
        Instant payUntil = now.plus(props.pools().paymentTimeout()).truncatedTo(ChronoUnit.SECONDS);
        part.setPayUntil(payUntil.isBefore(pool.getDeadline()) ? payUntil : pool.getDeadline());

        BigDecimal share = BigDecimal.ZERO;
        for (Line line : lines) {
            PoolItem item = pool.getItems().stream().filter(i -> i.getProductId() == line.productId()).findFirst()
                    .orElseThrow(ApiException::notFound);
            if (line.qty().compareTo(item.remainingQty()) > 0) { // T6
                throw ApiException.conflict("NOT_ENOUGH_LEFT", item.remainingQty().stripTrailingZeros().toPlainString());
            }
            BigDecimal gross = ShareCalculator.grossShare(item.remainingAmount(), item.remainingQty(), line.qty());
            BigDecimal discount = social ? ShareCalculator.discount(gross, item.getSocialDiscountPct()) : BigDecimal.ZERO;
            item.setReservedQty(item.getReservedQty().add(line.qty()));
            item.setReservedAmount(item.getReservedAmount().add(gross));
            var pi = new ParticipationItem();
            pi.setParticipation(part);
            pi.setPoolItem(item);
            pi.setQty(line.qty());
            pi.setGrossAmount(gross);
            pi.setDiscountAmount(discount);
            part.getItems().add(pi);
            share = share.add(gross).subtract(discount);
        }
        if (share.signum() <= 0) throw ApiException.badRequest("SHARE_TOO_SMALL");
        part.setShareAmount(share);
        participations.saveAndFlush(part);
        payments.create(part.getId(), poolId, familyId, share);
        jobs.runAt(PaymentTimeoutJob.class, part.getId(), part.getPayUntil());
        return part.getId();
    }

    /** FR-18, FR-13: runs in the transaction of the webhook, which already holds the pool lock. */
    @EventListener
    public void onPaid(PaymentConfirmed e) {
        Participation part = participations.findById(e.participationId()).orElseThrow();
        part.setStatus(PAID);
        participations.flush();
        Pool pool = pools.findById(e.poolId()).orElseThrow();
        boolean everyonePaid = participations.findByPoolIdAndStatusIn(pool.getId(), Set.of(AWAITING_PAYMENT)).isEmpty();
        if (pool.getItems().stream().allMatch(PoolItem::full) && everyonePaid) close(pool);
    }

    private void close(Pool pool) {
        pool.setStatus(Pool.Status.CLOSED);
        pool.setClosedAt(clock.instant());
        var paid = participations.findByPoolIdAndStatusIn(pool.getId(), Set.of(PAID));
        var lines = pool.getItems().stream().map(i -> {
            BigDecimal amount = paid.stream().flatMap(p -> p.getItems().stream())
                    .filter(pi -> pi.getPoolItem().getId().equals(i.getId()))
                    .map(pi -> pi.getGrossAmount().subtract(pi.getDiscountAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
            return new PoolLine(i.getProductId(), i.getNameKk(), i.getNameRu(), i.getUnit(), i.getTargetQty(), i.getUnitPrice(),
                    amount, i.getRetailPrice());
        }).toList();
        var point = pool.getPickupPoint();
        events.publishEvent(new PoolClosed(pool.getId(), pool.getSupplierId(), point.getDistrictId(), point.getAddress(),
                pool.getExpectedDeliveryDate(), lines, paid.stream().map(Participation::getFamilyId).toList()));
    }

    /** FR-15. */
    public void leave(long participationId, long familyId) {
        long poolId = participations.poolIdOf(participationId).orElseThrow(ApiException::notFound);
        locks.lock("pool", poolId);
        Participation part = participations.findById(participationId).filter(p -> p.getFamilyId() == familyId)
                .orElseThrow(ApiException::notFound);
        requireCollecting(pools.findById(poolId).orElseThrow());
        if (part.getStatus() != AWAITING_PAYMENT && part.getStatus() != PAID) throw ApiException.conflict("POOL_NOT_OPEN");
        release(part);
    }

    /** Gives the quantity back to the pool and the money back to the family. */
    private void release(Participation part) {
        for (var pi : part.getItems()) {
            var item = pi.getPoolItem();
            item.setReservedQty(item.getReservedQty().subtract(pi.getQty()));
            item.setReservedAmount(item.getReservedAmount().subtract(pi.getGrossAmount()));
        }
        part.setStatus(part.getStatus() == PAID ? REFUNDED : CANCELLED);
        payments.cancelOrRefund(part.getId());
    }

    public void cancel(long poolId, CurrentUser user) {
        locks.lock("pool", poolId);
        Pool pool = pools.findById(poolId).orElseThrow(ApiException::notFound);
        if (pool.getCreatedBy() != user.id() && !user.is(Role.ADMIN)) throw ApiException.forbidden("ACCESS_DENIED");
        requireCollecting(pool);
        cancel(pool);
    }

    private void cancel(Pool pool) {
        var active = participations.findByPoolIdAndStatusIn(pool.getId(), Set.of(AWAITING_PAYMENT, PAID));
        active.forEach(this::release);
        pool.setStatus(Pool.Status.CANCELLED);
        pool.getItems().stream().sorted(Comparator.comparing(PoolItem::getProductId))
                .forEach(i -> catalogue.returnStock(i.getProductId(), i.getTargetQty()));
        events.publishEvent(new PoolCancelled(pool.getId(), pool.getCreatedBy(), active.stream().map(Participation::getFamilyId).toList()));
    }

    void onDeadline(long poolId) {
        locks.lock("pool", poolId);
        Pool pool = pools.findById(poolId).orElseThrow();
        if (pool.getStatus() == Pool.Status.COLLECTING && !clock.instant().isBefore(pool.getDeadline())) cancel(pool);
    }

    void onPaymentTimeout(long participationId) {
        locks.lock("pool", participations.poolIdOf(participationId).orElseThrow());
        Participation part = participations.findById(participationId).orElseThrow();
        if (part.getStatus() == AWAITING_PAYMENT && !clock.instant().isBefore(part.getPayUntil())) release(part);
    }

    @Override
    public void markDelivered(long poolId) {
        locks.lock("pool", poolId);
        Pool pool = pools.findById(poolId).orElseThrow(ApiException::notFound);
        if (pool.getStatus() != Pool.Status.CLOSED) throw ApiException.conflict("ORDER_STATUS");
        pool.setStatus(Pool.Status.DELIVERED);
        var families = participations.findByPoolIdAndStatusIn(poolId, Set.of(PAID)).stream().map(Participation::getFamilyId).toList();
        events.publishEvent(new PoolDelivered(poolId, pool.getPickupPoint().getAddress(), families));
    }

    /** FR-23: the person at the pick-up point scans the family's QR code. */
    public Participation handOver(String token, long userId) {
        locks.lock("pool", participations.poolIdOfToken(token).orElseThrow(ApiException::notFound));
        Participation part = participations.findByPickupToken(token).orElseThrow();
        Pool pool = pools.findById(part.getPoolId()).orElseThrow();
        if (pool.getHandoverUserId() != userId) throw ApiException.forbidden("ACCESS_DENIED");
        if (part.getStatus() == COLLECTED) throw ApiException.conflict("ALREADY_COLLECTED");
        if (pool.getStatus() != Pool.Status.DELIVERED || part.getStatus() != PAID) throw ApiException.conflict("NOT_DELIVERED");
        part.setStatus(COLLECTED);
        return part;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasCollected(long poolId, long familyId) {
        return participations.existsByPoolIdAndFamilyIdAndStatusIn(poolId, familyId, Set.of(COLLECTED));
    }

    private Pool lockCollecting(long poolId) {
        locks.lock("pool", poolId);
        Pool pool = pools.findById(poolId).orElseThrow(ApiException::notFound);
        requireCollecting(pool);
        return pool;
    }

    private void requireCollecting(Pool pool) {
        if (pool.getStatus() != Pool.Status.COLLECTING || !clock.instant().isBefore(pool.getDeadline())) throw ApiException.conflict("POOL_NOT_OPEN");
    }

    private static void requireDistinct(List<Line> lines) {
        if (lines.stream().map(Line::productId).distinct().count() != lines.size()) throw ApiException.badRequest("DUPLICATE_PRODUCT");
    }
}
