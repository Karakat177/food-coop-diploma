package kz.foodcoop.pools.internal;

import kz.foodcoop.shared.ApiException;
import kz.foodcoop.shared.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** Read-only SQL for pool cards, the map and merge suggestions. */
@Repository
@RequiredArgsConstructor
class PoolQueries {
    private final JdbcClient jdbc;
    private final AppProperties props;

    record PointDto(long id, String name, String address, String openingHours, long districtId, double lat, double lon, Double distanceM) {}

    /** {@code savingPct} compares the pool price with the average retail price (FR-35). */
    record ItemDto(long productId, String nameKk, String nameRu, String unit, BigDecimal targetQty, BigDecimal paidQty,
                   BigDecimal remainingQty, BigDecimal unitPrice, BigDecimal retailPrice, BigDecimal savingPerUnit,
                   BigDecimal savingPct, BigDecimal socialDiscountPct) {}

    record PoolCard(long id, String status, String createdByRole, long createdBy, long supplierId, String supplierName, Instant deadline,
                    LocalDate expectedDeliveryDate, int progressPct, int participants, PointDto pickupPoint, List<ItemDto> items) {}

    record MergeCandidate(long poolId, long createdBy, double distanceM) {}

    private static final String CARD = """
            SELECT p.id, p.status, p.created_by_role, p.created_by, p.supplier_id, p.supplier_name, p.deadline, p.expected_delivery_date,
                   (SELECT count(*) FROM pools.participation x WHERE x.pool_id = p.id AND x.status IN ('PAID','COLLECTED')) participants,
                   pt.id point_id, pt.name, pt.address, pt.opening_hours, pt.district_id, pt.lat, pt.lon,
                   ST_Distance(pt.location, ST_SetSRID(ST_MakePoint(CAST(:lon AS float8), CAST(:lat AS float8)), 4326)::geography) distance
            FROM pools.pool p JOIN pools.pickup_point pt ON pt.id = p.pickup_point_id
            """;

    /** FR-10: with coordinates searches by distance, otherwise by district. */
    List<PoolCard> open(Double lat, Double lon, Integer radiusM, Long districtId, Long productId, int page) {
        return cards(CARD + """
                WHERE p.status = 'COLLECTING' AND p.deadline > now()
                  AND (CAST(:lat AS float8) IS NULL OR ST_DWithin(pt.location, ST_SetSRID(ST_MakePoint(CAST(:lon AS float8), CAST(:lat AS float8)), 4326)::geography, :radius))
                  AND (CAST(:district AS bigint) IS NULL OR pt.district_id = :district)
                  AND (CAST(:product AS bigint) IS NULL OR EXISTS (SELECT 1 FROM pools.pool_item i WHERE i.pool_id = p.id AND i.product_id = :product))
                ORDER BY distance NULLS LAST, p.deadline, p.id LIMIT 50 OFFSET :offset
                """, params(lat, lon, radiusM, districtId, productId, page));
    }

    PoolCard one(long id) {
        return cards(CARD + "WHERE p.id = :id", withNoPosition(Map.of("id", id))).stream().findFirst().orElseThrow(ApiException::notFound);
    }

    Map<Long, PoolCard> byIds(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return cards(CARD + "WHERE p.id IN (:ids)", withNoPosition(Map.of("ids", ids))).stream().collect(Collectors.toMap(PoolCard::id, c -> c));
    }

    /** Pools the user opened, supplies or hands over. */
    List<PoolCard> managedBy(long userId) {
        return cards(CARD + "WHERE :user IN (p.created_by, p.supplier_id, p.handover_user_id) ORDER BY p.id DESC LIMIT 100", withNoPosition(Map.of("user", userId)));
    }

    private Map<String, Object> params(Double lat, Double lon, Integer radius, Long district, Long product, int page) {
        var m = new HashMap<String, Object>();
        m.put("lat", lat);
        m.put("lon", lon);
        m.put("radius", radius == null ? props.pools().searchRadiusM() : radius);
        m.put("district", district);
        m.put("product", product);
        m.put("offset", Math.max(page, 0) * 50);
        return m;
    }

    private static Map<String, Object> withNoPosition(Map<String, Object> params) {
        var m = new HashMap<>(params);
        m.put("lat", null);
        m.put("lon", null);
        return m;
    }

    private List<PoolCard> cards(String sql, Map<String, Object> params) {
        var cards = jdbc.sql(sql).params(params).query((rs, n) -> new PoolCard(rs.getLong("id"), rs.getString("status"),
                rs.getString("created_by_role"), rs.getLong("created_by"), rs.getLong("supplier_id"), rs.getString("supplier_name"),
                rs.getObject("deadline", OffsetDateTime.class).toInstant(), rs.getObject("expected_delivery_date", LocalDate.class), 0,
                rs.getInt("participants"), new PointDto(rs.getLong("point_id"), rs.getString("name"), rs.getString("address"),
                rs.getString("opening_hours"), rs.getLong("district_id"), rs.getDouble("lat"), rs.getDouble("lon"),
                rs.getObject("distance", Double.class)), List.of())).list();
        if (cards.isEmpty()) return cards;
        var items = new HashMap<Long, List<ItemDto>>();
        jdbc.sql("""
                SELECT i.*, coalesce((SELECT sum(pi.qty) FROM pools.participation_item pi JOIN pools.participation x ON x.id = pi.participation_id
                                      WHERE pi.pool_item_id = i.id AND x.status IN ('PAID','COLLECTED')), 0) paid
                FROM pools.pool_item i WHERE i.pool_id IN (:ids) ORDER BY i.id""")
                .param("ids", cards.stream().map(PoolCard::id).toList())
                .query(rs -> {
                    BigDecimal target = rs.getBigDecimal("target_qty"), price = rs.getBigDecimal("unit_price"), retail = rs.getBigDecimal("retail_price");
                    BigDecimal saving = retail == null ? null : retail.subtract(price);
                    items.computeIfAbsent(rs.getLong("pool_id"), k -> new ArrayList<>()).add(new ItemDto(rs.getLong("product_id"),
                            rs.getString("name_kk"), rs.getString("name_ru"), rs.getString("unit"), target, rs.getBigDecimal("paid"),
                            target.subtract(rs.getBigDecimal("reserved_qty")), price, retail, saving,
                            saving == null ? null : saving.multiply(BigDecimal.valueOf(100)).divide(retail, 1, RoundingMode.HALF_UP),
                            rs.getBigDecimal("social_discount_pct")));
                });
        return cards.stream().map(c -> {
            var list = items.getOrDefault(c.id(), List.of());
            return new PoolCard(c.id(), c.status(), c.createdByRole(), c.createdBy(), c.supplierId(), c.supplierName(), c.deadline(),
                    c.expectedDeliveryDate(), progress(list), c.participants(), c.pickupPoint(), list);
        }).toList();
    }

    /** Average over products, because kilograms and litres cannot be added. Rounded down: 100 % means really full. */
    private static int progress(List<ItemDto> items) {
        return (int) Math.floor(items.stream().mapToDouble(i -> i.paidQty().doubleValue() / i.targetQty().doubleValue()).average().orElse(0) * 100 + 1e-9);
    }

    List<PointDto> points(Double lat, Double lon, Integer radiusM, Long districtId) {
        return jdbc.sql("""
                SELECT id, name, address, opening_hours, district_id, lat, lon,
                       ST_Distance(location, ST_SetSRID(ST_MakePoint(CAST(:lon AS float8), CAST(:lat AS float8)), 4326)::geography) distance_m
                FROM pools.pickup_point WHERE active
                  AND (CAST(:lat AS float8) IS NULL OR ST_DWithin(location, ST_SetSRID(ST_MakePoint(CAST(:lon AS float8), CAST(:lat AS float8)), 4326)::geography, :radius))
                  AND (CAST(:district AS bigint) IS NULL OR district_id = :district)
                ORDER BY distance_m NULLS LAST, id LIMIT 200""")
                .params(params(lat, lon, radiusM, districtId, null, 0)).query(PointDto.class).list();
    }

    /** FR-16: open pools of the same supplier with a common product within 1 km. */
    List<MergeCandidate> mergeCandidates(long poolId) {
        return jdbc.sql("""
                SELECT o.id pool_id, o.created_by, ST_Distance(a.location, b.location) distance_m
                FROM pools.pool p JOIN pools.pickup_point a ON a.id = p.pickup_point_id
                JOIN pools.pool o ON o.supplier_id = p.supplier_id AND o.id <> p.id AND o.status = 'COLLECTING' AND o.deadline > now()
                JOIN pools.pickup_point b ON b.id = o.pickup_point_id
                WHERE p.id = :id AND p.status = 'COLLECTING' AND ST_DWithin(a.location, b.location, :radius)
                  AND EXISTS (SELECT 1 FROM pools.pool_item x JOIN pools.pool_item y ON y.product_id = x.product_id WHERE x.pool_id = p.id AND y.pool_id = o.id)
                ORDER BY distance_m LIMIT 10""")
                .param("id", poolId).param("radius", props.pools().mergeRadiusM()).query(MergeCandidate.class).list();
    }
}
