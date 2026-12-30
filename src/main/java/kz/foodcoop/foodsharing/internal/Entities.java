package kz.foodcoop.foodsharing.internal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Entity
@Table(name = "surplus_listing", schema = "sharing")
@Getter
@Setter
class SurplusListing {
    enum Status { ACTIVE, ENDED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private long retailerId;
    private String retailerName;
    private String name;
    private String photoKey;
    private String storageConditions;
    private int qty;
    /** Reserved now or already collected. */
    private int takenQty;
    private BigDecimal itemWeightKg;
    private BigDecimal originalPrice;
    private BigDecimal price;
    private Instant expiresAt;
    private Instant pickupFrom;
    private Instant pickupTo;
    private Instant earlyAccessUntil;
    private String address;
    private double lat;
    private double lon;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Instant createdAt;

    boolean free() { return price.signum() == 0; }
}

@Entity
@Table(name = "reservation", schema = "sharing")
@Getter
@Setter
class Reservation {
    enum Status { ACTIVE, COLLECTED, EXPIRED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    private SurplusListing listing;
    private long familyId;
    private int qty;
    private boolean free;
    private String pickupCode;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Instant expiresAt;
    private Instant createdAt;
}

interface ListingRepository extends JpaRepository<SurplusListing, Long> {
    List<SurplusListing> findTop100ByRetailerIdOrderByIdDesc(long retailerId);
}

interface ReservationRepository extends JpaRepository<Reservation, Long> {
    @Query("select r from Reservation r join fetch r.listing where r.familyId = :familyId order by r.id desc")
    List<Reservation> ofFamily(long familyId);

    @Query("select r from Reservation r join fetch r.listing where r.pickupCode = :code")
    Optional<Reservation> byCode(String code);

    @Query("select r.listing.id from Reservation r where r.id = :id")
    Optional<Long> listingIdOf(long id);

    @Query("select r.listing.id from Reservation r where r.pickupCode = :code")
    Optional<Long> listingIdOfCode(String code);

    /** Free items the family holds now or has already collected since midnight. */
    @Query("select count(r) from Reservation r where r.familyId = :familyId and r.free and (r.status = 'ACTIVE' or (r.status = 'COLLECTED' and r.createdAt >= :midnight))")
    long freeCount(long familyId, Instant midnight);

    List<Reservation> findByListingIdAndStatus(long listingId, Reservation.Status status);
}
