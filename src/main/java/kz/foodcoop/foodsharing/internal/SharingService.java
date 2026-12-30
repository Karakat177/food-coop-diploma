package kz.foodcoop.foodsharing.internal;

import kz.foodcoop.foodsharing.ReservationExpired;
import kz.foodcoop.foodsharing.SharingApi;
import kz.foodcoop.foodsharing.internal.SharingController.ListingRequest;
import kz.foodcoop.shared.*;
import kz.foodcoop.users.UserApi;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
@Transactional
class SharingService implements SharingApi {
    private static final SecureRandom RANDOM = new SecureRandom();
    /** No 0/O, 1/I/L: the code is read aloud at the counter. */
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

    private final ListingRepository listings;
    private final ReservationRepository reservations;
    private final FileStorage files;
    private final UserApi users;
    private final Locks locks;
    private final Jobs jobs;
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;
    private final AppProperties props;
    private final Clock clock;

    /** FR-24. */
    public SurplusListing publish(long retailerId, ListingRequest r) {
        Instant now = clock.instant();
        Instant from = r.pickupFrom().truncatedTo(ChronoUnit.SECONDS), to = r.pickupTo().truncatedTo(ChronoUnit.SECONDS);
        if (!from.isBefore(to) || !to.isAfter(now) || !to.isBefore(r.expiresAt())) throw ApiException.badRequest("PICKUP_WINDOW");
        if (r.price().compareTo(r.originalPrice()) >= 0) throw ApiException.badRequest("PRICE_NOT_DISCOUNTED");
        if (!r.photoKey().startsWith("photos/") || !files.exists(r.photoKey())) throw ApiException.badRequest("PHOTO_MISSING");
        var l = new SurplusListing();
        l.setRetailerId(retailerId);
        l.setRetailerName(users.get(retailerId).displayName());
        l.setName(r.name().strip());
        l.setPhotoKey(r.photoKey());
        l.setStorageConditions(r.storageConditions().strip());
        l.setQty(r.qty());
        l.setItemWeightKg(r.itemWeightKg());
        l.setOriginalPrice(r.originalPrice());
        l.setPrice(r.price());
        l.setExpiresAt(r.expiresAt());
        l.setPickupFrom(from);
        l.setPickupTo(to);
        l.setEarlyAccessUntil(l.free() ? now.plus(props.sharing().earlyAccess()) : null);
        l.setAddress(r.address());
        l.setLat(r.lat());
        l.setLon(r.lon());
        l.setStatus(SurplusListing.Status.ACTIVE);
        l.setCreatedAt(now);
        listings.save(l);
        jobs.runAt(ListingEndJob.class, l.getId(), to);
        return l;
    }

    /** FR-25, FR-26, FR-27. */
    public Reservation reserve(long listingId, long familyId, int qty) {
        locks.lock("listing", listingId);
        locks.lock("sharing-family", familyId);
        SurplusListing l = listings.findById(listingId).orElseThrow(ApiException::notFound);
        Instant now = clock.instant();
        if (l.getStatus() != SurplusListing.Status.ACTIVE || !now.isBefore(l.getPickupTo())) throw ApiException.conflict("LISTING_ENDED");
        if (l.getEarlyAccessUntil() != null && now.isBefore(l.getEarlyAccessUntil()) && !users.get(familyId).socialVerified()) {
            throw ApiException.conflict("EARLY_ACCESS");
        }
        if (l.free()) {
            Instant midnight = LocalDate.ofInstant(now, props.zone()).atStartOfDay(props.zone()).toInstant();
            if (reservations.freeCount(familyId, midnight) >= props.sharing().freePerDay()) throw ApiException.conflict("FREE_LIMIT", props.sharing().freePerDay());
        }
        int left = l.getQty() - l.getTakenQty();
        if (qty > left) throw ApiException.conflict("NOT_ENOUGH_LEFT", left);
        l.setTakenQty(l.getTakenQty() + qty);

        var r = new Reservation();
        r.setListing(l);
        r.setFamilyId(familyId);
        r.setQty(qty);
        r.setFree(l.free());
        r.setPickupCode(code());
        r.setStatus(Reservation.Status.ACTIVE);
        r.setCreatedAt(now);
        // held for a few hours from the moment collection is possible, so that an uncollected item can still go to someone else
        Instant start = now.isAfter(l.getPickupFrom()) ? now : l.getPickupFrom();
        Instant until = start.plus(props.sharing().reservationHold()).truncatedTo(ChronoUnit.SECONDS);
        r.setExpiresAt(until.isBefore(l.getPickupTo()) ? until : l.getPickupTo());
        reservations.save(r);
        jobs.runAt(ReservationExpiryJob.class, r.getId(), r.getExpiresAt());
        return r;
    }

    private static String code() {
        var sb = new StringBuilder("FC-");
        for (int i = 0; i < 8; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    public void cancel(long reservationId, long familyId) {
        locks.lock("listing", reservations.listingIdOf(reservationId).orElseThrow(ApiException::notFound));
        Reservation r = reservations.findById(reservationId).filter(x -> x.getFamilyId() == familyId).orElseThrow(ApiException::notFound);
        if (r.getStatus() != Reservation.Status.ACTIVE) throw ApiException.conflict("RESERVATION_NOT_ACTIVE");
        giveBack(r, Reservation.Status.CANCELLED);
    }

    /** The shop types or scans the code and gives the goods; payment is made at the counter. */
    public Reservation collect(String code, long retailerId) {
        locks.lock("listing", reservations.listingIdOfCode(code).orElseThrow(ApiException::notFound));
        Reservation r = reservations.byCode(code).filter(x -> x.getListing().getRetailerId() == retailerId).orElseThrow(ApiException::notFound);
        Instant now = clock.instant();
        if (r.getStatus() != Reservation.Status.ACTIVE || !now.isBefore(r.getExpiresAt())) throw ApiException.conflict("RESERVATION_NOT_ACTIVE");
        if (now.isBefore(r.getListing().getPickupFrom())) throw ApiException.conflict("TOO_EARLY");
        r.setStatus(Reservation.Status.COLLECTED);
        return r;
    }

    /** T7: the quantity becomes available again. */
    void onReservationExpiry(long reservationId) {
        locks.lock("listing", reservations.listingIdOf(reservationId).orElseThrow());
        Reservation r = reservations.findById(reservationId).orElseThrow();
        if (r.getStatus() == Reservation.Status.ACTIVE && !clock.instant().isBefore(r.getExpiresAt())) expire(r);
    }

    void onListingEnd(long listingId) {
        locks.lock("listing", listingId);
        SurplusListing l = listings.findById(listingId).orElseThrow();
        if (!clock.instant().isBefore(l.getPickupTo())) end(l);
    }

    public void close(long listingId, long retailerId) {
        locks.lock("listing", listingId);
        end(listings.findById(listingId).filter(l -> l.getRetailerId() == retailerId).orElseThrow(ApiException::notFound));
    }

    private void end(SurplusListing l) {
        l.setStatus(SurplusListing.Status.ENDED);
        reservations.findByListingIdAndStatus(l.getId(), Reservation.Status.ACTIVE).forEach(this::expire);
    }

    private void expire(Reservation r) {
        giveBack(r, Reservation.Status.EXPIRED);
        events.publishEvent(new ReservationExpired(r.getId(), r.getFamilyId(), r.getListing().getName()));
    }

    private static void giveBack(Reservation r, Reservation.Status status) {
        r.setStatus(status);
        r.getListing().setTakenQty(r.getListing().getTakenQty() - r.getQty());
    }

    @Override
    @Transactional(readOnly = true)
    public Totals totals() {
        return jdbc.sql("""
                SELECT count(*) collected_reservations, coalesce(sum(r.qty * l.item_weight_kg), 0) rescued_kg,
                       coalesce(sum(r.qty * (l.original_price - l.price)), 0) family_savings
                FROM sharing.reservation r JOIN sharing.surplus_listing l ON l.id = r.listing_id WHERE r.status = 'COLLECTED'""")
                .query((rs, n) -> new Totals(rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3))).single();
    }

    record ListingDto(long id, long retailerId, String retailerName, String name, String photoUrl, String storageConditions, int qty,
                      int availableQty, BigDecimal originalPrice, BigDecimal price, int discountPct, Instant expiresAt, Instant pickupFrom,
                      Instant pickupTo, Instant earlyAccessUntil, String address, double lat, double lon, Double distanceM, String status) {}

    /** Offers near the family; fully reserved and ended ones are hidden. */
    @Transactional(readOnly = true)
    public java.util.List<ListingDto> near(Double lat, Double lon, int radiusM, int page) {
        return jdbc.sql("""
                SELECT *, ST_Distance(location, ST_SetSRID(ST_MakePoint(CAST(:lon AS float8), CAST(:lat AS float8)), 4326)::geography) distance
                FROM sharing.surplus_listing
                WHERE status = 'ACTIVE' AND taken_qty < qty AND pickup_to > now()
                  AND (CAST(:lat AS float8) IS NULL OR ST_DWithin(location, ST_SetSRID(ST_MakePoint(CAST(:lon AS float8), CAST(:lat AS float8)), 4326)::geography, :radius))
                ORDER BY distance NULLS LAST, pickup_to, id LIMIT 50 OFFSET :offset""")
                .param("lat", lat).param("lon", lon).param("radius", radiusM).param("offset", Math.max(page, 0) * 50)
                .query((rs, n) -> {
                    var original = rs.getBigDecimal("original_price");
                    var price = rs.getBigDecimal("price");
                    return new ListingDto(rs.getLong("id"), rs.getLong("retailer_id"), rs.getString("retailer_name"), rs.getString("name"),
                            photoUrl(rs.getString("photo_key")), rs.getString("storage_conditions"), rs.getInt("qty"),
                            rs.getInt("qty") - rs.getInt("taken_qty"), original, price, discountPct(original, price),
                            rs.getTimestamp("expires_at").toInstant(), rs.getTimestamp("pickup_from").toInstant(),
                            rs.getTimestamp("pickup_to").toInstant(),
                            rs.getTimestamp("early_access_until") == null ? null : rs.getTimestamp("early_access_until").toInstant(),
                            rs.getString("address"), rs.getDouble("lat"), rs.getDouble("lon"), rs.getObject("distance", Double.class), rs.getString("status"));
                }).list();
    }

    static ListingDto dto(SurplusListing l) {
        return new ListingDto(l.getId(), l.getRetailerId(), l.getRetailerName(), l.getName(), photoUrl(l.getPhotoKey()), l.getStorageConditions(),
                l.getQty(), l.getQty() - l.getTakenQty(), l.getOriginalPrice(), l.getPrice(), discountPct(l.getOriginalPrice(), l.getPrice()),
                l.getExpiresAt(), l.getPickupFrom(), l.getPickupTo(), l.getEarlyAccessUntil(), l.getAddress(), l.getLat(), l.getLon(), null, l.getStatus().name());
    }

    private static String photoUrl(String key) { return "/api/files/" + key; }

    private static int discountPct(BigDecimal original, BigDecimal price) {
        return original.subtract(price).multiply(BigDecimal.valueOf(100)).divide(original, 0, java.math.RoundingMode.HALF_UP).intValue();
    }
}
