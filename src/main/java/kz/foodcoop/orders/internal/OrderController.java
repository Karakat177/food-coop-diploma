package kz.foodcoop.orders.internal;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.foodcoop.shared.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Tag(name = "6. Supplier orders")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class OrderController {
    private final OrderService service;
    private final SupplierOrderRepository orders;

    record ItemDto(long productId, String nameKk, String nameRu, String unit, BigDecimal qty, BigDecimal unitPrice, BigDecimal amount) {}
    record OrderDto(long id, long poolId, SupplierOrder.Status status, String pickupAddress, LocalDate expectedDeliveryDate,
                    BigDecimal total, Instant fundsReleasedAt, Instant createdAt, Instant deliveredAt, List<ItemDto> items) {
        static OrderDto of(SupplierOrder o) {
            return new OrderDto(o.getId(), o.getPoolId(), o.getStatus(), o.getPickupAddress(), o.getExpectedDeliveryDate(), o.getTotal(),
                    o.getFundsReleasedAt(), o.getCreatedAt(), o.getDeliveredAt(), o.getItems().stream().map(i -> new ItemDto(i.getProductId(),
                    i.getNameKk(), i.getNameRu(), i.getUnit(), i.getQty(), i.getUnitPrice(), i.getAmount())).toList());
        }
    }
    record ReviewRequest(@NotNull @Min(1) @Max(5) Integer rating, @Size(max = 1000) String comment, @NotNull Boolean deliveredOnTime) {}

    @PreAuthorize("hasRole('SUPPLIER')")
    @GetMapping("/supplier/orders")
    @Transactional(readOnly = true)
    public List<OrderDto> list(@RequestParam(defaultValue = "0") int page) {
        return orders.findBySupplierIdOrderByIdDesc(CurrentUser.get().id(), PageRequest.of(Math.max(page, 0), 50)).map(OrderDto::of).toList();
    }

    @PreAuthorize("hasRole('SUPPLIER')")
    @PostMapping("/supplier/orders/{id}/confirm")
    void confirm(@PathVariable long id) { service.confirm(id, CurrentUser.get().id()); }

    @PreAuthorize("hasRole('SUPPLIER')")
    @PostMapping("/supplier/orders/{id}/deliver")
    void deliver(@PathVariable long id) { service.deliver(id, CurrentUser.get().id()); }

    @PreAuthorize("hasRole('SUPPLIER')")
    @GetMapping("/supplier/statistics")
    List<OrderService.WeeklySales> statistics() { return service.sales(CurrentUser.get().id()); }

    @PreAuthorize("hasRole('FAMILY')")
    @PostMapping("/pools/{poolId}/review")
    @ResponseStatus(HttpStatus.CREATED)
    void review(@PathVariable long poolId, @Valid @RequestBody ReviewRequest r) {
        service.review(poolId, CurrentUser.get().id(), r.rating(), r.comment(), r.deliveredOnTime());
    }

    @GetMapping("/suppliers/{id}/rating")
    OrderService.Rating rating(@PathVariable long id) { return service.rating(id); }
}
