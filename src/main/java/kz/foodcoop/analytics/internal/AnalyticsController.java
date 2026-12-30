package kz.foodcoop.analytics.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import kz.foodcoop.foodsharing.SharingApi;
import kz.foodcoop.orders.OrdersApi;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Tag(name = "8. Notifications and analytics")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class AnalyticsController {
    private final JdbcClient jdbc;
    private final OrdersApi orders;
    private final SharingApi sharing;

    /** {@code modelMae} and {@code naiveMae}: mean error of the model and of "same as last week" on past weeks. */
    record Forecast(long productId, long districtId, LocalDate week, String nameKk, String nameRu, BigDecimal qty, String model,
                    BigDecimal modelMae, BigDecimal naiveMae) {}
    record Impact(OrdersApi.Totals pools, SharingApi.Totals foodSharing) {}

    /** FR-30. */
    @PreAuthorize("hasAnyRole('SUPPLIER','RETAILER','ADMIN')")
    @GetMapping("/analytics/forecast")
    List<Forecast> forecast(@RequestParam(required = false) Long districtId) {
        return jdbc.sql("""
                SELECT product_id, district_id, week, name_kk, name_ru, qty, model, model_mae, naive_mae FROM analytics.demand_forecast
                WHERE week = (SELECT max(week) FROM analytics.demand_forecast) AND (CAST(:d AS bigint) IS NULL OR district_id = :d)
                ORDER BY qty DESC LIMIT 500""").param("d", districtId, java.sql.Types.BIGINT).query(Forecast.class).list();
    }

    /** FR-31. */
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/admin/impact")
    Impact impact() { return new Impact(orders.totals(), sharing.totals()); }
}
