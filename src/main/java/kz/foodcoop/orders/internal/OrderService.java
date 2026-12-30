package kz.foodcoop.orders.internal;

import kz.foodcoop.orders.OrdersApi;
import kz.foodcoop.pools.PoolApi;
import kz.foodcoop.pools.PoolClosed;
import kz.foodcoop.pools.PoolLine;
import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.AppProperties;
import kz.foodcoop.shared.Locks;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
class OrderService implements OrdersApi {
    private final SupplierOrderRepository orders;
    private final PoolApi pools;
    private final Locks locks;
    private final JdbcClient jdbc;
    private final AppProperties props;
    private final Clock clock;

    /** FR-19: one combined order, created in the same transaction that closes the pool. */
    @EventListener
    public void onPoolClosed(PoolClosed e) {
        var order = new SupplierOrder();
        order.setPoolId(e.poolId());
        order.setSupplierId(e.supplierId());
        order.setDistrictId(e.districtId());
        order.setPickupAddress(e.pickupAddress());
        order.setExpectedDeliveryDate(e.expectedDeliveryDate());
        order.setTotal(e.lines().stream().map(PoolLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        order.setStatus(SupplierOrder.Status.NEW);
        order.setCreatedAt(clock.instant());
        order.setFundsReleasedAt(clock.instant());
        for (PoolLine line : e.lines()) {
            var item = new OrderItem();
            item.setProductId(line.productId());
            item.setNameKk(line.nameKk());
            item.setNameRu(line.nameRu());
            item.setUnit(line.unit());
            item.setQty(line.qty());
            item.setUnitPrice(line.unitPrice());
            item.setAmount(line.amount());
            item.setRetailPrice(line.retailPrice());
            order.getItems().add(item);
        }
        orders.save(order);
    }

    /** FR-28: NEW → CONFIRMED. */
    public void confirm(long orderId, long supplierId) { move(orderId, supplierId, SupplierOrder.Status.NEW, SupplierOrder.Status.CONFIRMED); }

    /** FR-22: CONFIRMED → DELIVERED; families are told that they can come. */
    public void deliver(long orderId, long supplierId) {
        SupplierOrder order = move(orderId, supplierId, SupplierOrder.Status.CONFIRMED, SupplierOrder.Status.DELIVERED);
        order.setDeliveredAt(clock.instant());
        pools.markDelivered(order.getPoolId());
    }

    private SupplierOrder move(long id, long supplierId, SupplierOrder.Status from, SupplierOrder.Status to) {
        locks.lock("order", id);
        SupplierOrder order = orders.findById(id).filter(o -> o.getSupplierId() == supplierId).orElseThrow(ApiException::notFound);
        if (order.getStatus() != from) throw ApiException.conflict("ORDER_STATUS");
        order.setStatus(to);
        return order;
    }

    /** FR-37: only a family that has received the goods, once per pool. */
    public void review(long poolId, long familyId, int rating, String comment, boolean onTime) {
        SupplierOrder order = orders.findByPoolId(poolId).orElseThrow(ApiException::notFound);
        if (!pools.hasCollected(poolId, familyId)) throw ApiException.conflict("REVIEW_AFTER_COLLECTION");
        int added = jdbc.sql("""
                INSERT INTO orders.supplier_review (pool_id, supplier_id, family_id, rating, comment, delivered_on_time, created_at)
                VALUES (:pool, :supplier, :family, :rating, :comment, :onTime, now()) ON CONFLICT DO NOTHING""")
                .param("pool", poolId).param("supplier", order.getSupplierId()).param("family", familyId)
                .param("rating", rating).param("comment", comment).param("onTime", onTime).update();
        if (added == 0) throw ApiException.conflict("ALREADY_REVIEWED");
    }

    record Rating(long supplierId, BigDecimal average, long reviews, BigDecimal onTimePct) {}

    @Transactional(readOnly = true)
    public Rating rating(long supplierId) {
        return jdbc.sql("""
                SELECT CAST(:id AS bigint) supplier_id, round(avg(rating), 1) average, count(*) reviews,
                       round(100.0 * count(*) FILTER (WHERE delivered_on_time) / nullif(count(*), 0), 0) on_time_pct
                FROM orders.supplier_review WHERE supplier_id = :id""").param("id", supplierId).query(Rating.class).single();
    }

    record WeeklySales(LocalDate week, long productId, String nameKk, String nameRu, String unit, BigDecimal qty, BigDecimal amount) {}

    /** FR-29: delivered orders by product and week (weeks start on Monday, local time). */
    @Transactional(readOnly = true)
    public List<WeeklySales> sales(long supplierId) {
        return jdbc.sql("""
                SELECT CAST(date_trunc('week', o.delivered_at AT TIME ZONE :zone) AS date) week, i.product_id,
                       max(i.name_kk) name_kk, max(i.name_ru) name_ru, i.unit, sum(i.qty) qty, sum(i.amount) amount
                FROM orders.supplier_order o JOIN orders.order_item i ON i.order_id = o.id
                WHERE o.supplier_id = :id AND o.status = 'DELIVERED'
                GROUP BY 1, i.product_id, i.unit ORDER BY 1 DESC, i.product_id LIMIT 500""")
                .param("id", supplierId).param("zone", props.zone().getId()).query(WeeklySales.class).list();
    }

    @Override
    @Transactional(readOnly = true)
    public Totals totals() {
        return jdbc.sql("""
                SELECT count(DISTINCT o.id) delivered_orders, coalesce(sum(i.amount), 0) paid_by_families,
                       coalesce(sum(i.retail_price * i.qty - i.amount) FILTER (WHERE i.retail_price IS NOT NULL), 0) family_savings
                FROM orders.supplier_order o JOIN orders.order_item i ON i.order_id = o.id WHERE o.status = 'DELIVERED'""")
                .query(Totals.class).single();
    }
}
