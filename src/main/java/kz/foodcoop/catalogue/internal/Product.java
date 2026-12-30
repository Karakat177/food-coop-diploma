package kz.foodcoop.catalogue.internal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "product", schema = "catalogue")
@Getter
@Setter
class Product {
    enum Unit { KG, L, PCS }

    @Embeddable
    record Tier(@Column(name = "from_qty") BigDecimal fromQty, @Column(name = "price") BigDecimal price) {}

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long supplierId;
    private String supplierName;
    private String nameKk;
    private String nameRu;
    private String category;
    @Enumerated(EnumType.STRING)
    private Unit unit;
    private boolean ssfp;
    private BigDecimal wholesalePrice;
    private BigDecimal minOrderQty;
    private BigDecimal availableQty;
    private BigDecimal retailReferencePrice;
    private BigDecimal socialDiscountPct;
    private boolean active = true;
    private Instant createdAt;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "price_tier", schema = "catalogue", joinColumns = @JoinColumn(name = "product_id"))
    @org.hibernate.annotations.BatchSize(size = 50)
    private Set<Tier> tiers = new HashSet<>();

    /** The tier with the largest threshold that the quantity reaches; the base price below the first tier. */
    BigDecimal priceFor(BigDecimal qty) {
        return tiers.stream().filter(t -> t.fromQty().compareTo(qty) <= 0)
                .max(Comparator.comparing(Tier::fromQty)).map(Tier::price).orElse(wholesalePrice);
    }
}
