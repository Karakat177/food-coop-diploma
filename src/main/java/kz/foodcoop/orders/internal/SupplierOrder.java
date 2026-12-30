package kz.foodcoop.orders.internal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "supplier_order", schema = "orders")
@Getter
@Setter
class SupplierOrder {
    enum Status { NEW, CONFIRMED, DELIVERED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long poolId;
    private long supplierId;
    private long districtId;
    private String pickupAddress;
    private LocalDate expectedDeliveryDate;
    private BigDecimal total;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Instant fundsReleasedAt;
    private Instant createdAt;
    private Instant deliveredAt;
    @OneToMany(cascade = CascadeType.ALL)
    @JoinColumn(name = "order_id", nullable = false)
    @OrderBy("id")
    @org.hibernate.annotations.BatchSize(size = 50)
    private List<OrderItem> items = new ArrayList<>();
}

@Entity
@Table(name = "order_item", schema = "orders")
@Getter
@Setter
class OrderItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long productId;
    private String nameKk;
    private String nameRu;
    private String unit;
    private BigDecimal qty;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private BigDecimal retailPrice;
}

interface SupplierOrderRepository extends org.springframework.data.jpa.repository.JpaRepository<SupplierOrder, Long> {
    org.springframework.data.domain.Page<SupplierOrder> findBySupplierIdOrderByIdDesc(long supplierId, org.springframework.data.domain.Pageable page);
    java.util.Optional<SupplierOrder> findByPoolId(long poolId);
}
