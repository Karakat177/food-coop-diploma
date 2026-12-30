package kz.foodcoop.pools.internal;

import jakarta.persistence.*;
import kz.foodcoop.shared.Role;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "pickup_point", schema = "pools")
@Getter
@Setter
class PickupPoint {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String address;
    private String openingHours;
    private long districtId;
    private Long responsibleUserId;
    private double lat;
    private double lon;
    private boolean active = true;
}

@Entity
@Table(name = "pool", schema = "pools")
@Getter
@Setter
class Pool {
    enum Status { COLLECTING, CLOSED, CANCELLED, DELIVERED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long createdBy;
    @Enumerated(EnumType.STRING)
    private Role createdByRole;
    private long supplierId;
    private String supplierName;
    @ManyToOne(fetch = FetchType.LAZY)
    private PickupPoint pickupPoint;
    /** Who hands the goods over: the organiser, or the person responsible for the pick-up point. */
    private long handoverUserId;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Instant deadline;
    private LocalDate expectedDeliveryDate;
    private Instant createdAt;
    private Instant closedAt;
    @OneToMany(mappedBy = "pool", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<PoolItem> items = new ArrayList<>();
}

@Entity
@Table(name = "pool_item", schema = "pools")
@Getter
@Setter
class PoolItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    private Pool pool;
    private long productId;
    private String nameKk;
    private String nameRu;
    private String unit;
    private BigDecimal targetQty;
    /** Quantity and money of families that have paid or still have time to pay. */
    private BigDecimal reservedQty = BigDecimal.ZERO;
    private BigDecimal reservedAmount = BigDecimal.ZERO;
    private BigDecimal unitPrice;
    private BigDecimal lineTotal;
    private BigDecimal retailPrice;
    private BigDecimal socialDiscountPct;

    BigDecimal remainingQty() { return targetQty.subtract(reservedQty); }
    BigDecimal remainingAmount() { return lineTotal.subtract(reservedAmount); }
    boolean full() { return remainingQty().signum() == 0; }
}

@Entity
@Table(name = "participation", schema = "pools")
@Getter
@Setter
class Participation {
    enum Status { AWAITING_PAYMENT, PAID, REFUNDED, CANCELLED, COLLECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long poolId;
    private long familyId;
    @Enumerated(EnumType.STRING)
    private Status status;
    private BigDecimal shareAmount;
    private Instant payUntil;
    private String pickupToken;
    private Instant createdAt;
    @OneToMany(mappedBy = "participation", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<ParticipationItem> items = new ArrayList<>();
}

@Entity
@Table(name = "participation_item", schema = "pools")
@Getter
@Setter
class ParticipationItem {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    private Participation participation;
    @ManyToOne(fetch = FetchType.LAZY)
    private PoolItem poolItem;
    private BigDecimal qty;
    private BigDecimal grossAmount;
    private BigDecimal discountAmount;
}
