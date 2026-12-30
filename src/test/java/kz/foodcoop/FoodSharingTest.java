package kz.foodcoop;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

class FoodSharingTest extends IntegrationTest {

    private Map<String, Object> bread(String shop, int price, int qty) {
        String photo = send(multipart("/api/retailer/photos").file(new MockMultipartFile("photo", "p.png", "image/png", PNG)), shop).ok()
                .body().path("photoKey").asText();
        Instant now = Instant.now();
        return new HashMap<>(Map.ofEntries(Map.entry("name", "Хлеб"), Map.entry("photoKey", photo), Map.entry("storageConditions", "+18…+25 °C"),
                Map.entry("qty", qty), Map.entry("itemWeightKg", 0.5), Map.entry("originalPrice", 300), Map.entry("price", price),
                Map.entry("expiresAt", now.plus(Duration.ofHours(12))), Map.entry("pickupFrom", now.minusSeconds(60)),
                Map.entry("pickupTo", now.plus(Duration.ofHours(8))), Map.entry("address", "A"), Map.entry("lat", LAT), Map.entry("lon", LON)));
    }

    private Reply reserve(String family, long listing, int qty) { return postAs(family, "/api/listings/" + listing + "/reserve", Map.of("qty", qty)); }

    private int available(String shop, long listing) {
        for (var l : getAs(shop, "/api/retailer/listings").ok().body()) if (l.path("id").asLong() == listing) return l.path("availableQty").asInt();
        throw new AssertionError("no listing");
    }

    @Test
    @DisplayName("FR-24: photo, storage conditions and expiry date are mandatory")
    void mandatoryFields() {
        String shop = business("RETAILER", true);
        for (String field : new String[]{"photoKey", "storageConditions", "expiresAt"}) {
            var body = bread(shop, 100, 1);
            body.remove(field);
            var reply = postAs(shop, "/api/retailer/listings", body);
            reply.fails(400, "VALIDATION");
            assertThat(reply.body().path("fields").has(field)).isTrue();
        }
        var body = bread(shop, 100, 1);
        body.put("photoKey", "photos/missing.png");
        postAs(shop, "/api/retailer/listings", body).fails(400, "PHOTO_MISSING");
        body = bread(shop, 100, 1);
        body.put("pickupTo", Instant.now().plus(Duration.ofHours(13)));
        postAs(shop, "/api/retailer/listings", body).fails(400, "PICKUP_WINDOW");
        postAs(shop, "/api/retailer/listings", bread(shop, 300, 1)).fails(400, "PRICE_NOT_DISCOUNTED");
        postAs(family("F"), "/api/retailer/listings", bread(shop, 100, 1)).fails(403, "ACCESS_DENIED");
    }

    @Test
    @DisplayName("T7: a reservation that was not collected expires and the item is available again")
    void expiry() throws Exception {
        String shop = business("RETAILER", true), f = family("F"), g = family("G");
        long listing = postAs(shop, "/api/retailer/listings", bread(shop, 100, 2)).ok().id();
        var r = reserve(f, listing, 2).ok();
        assertThat(r.body().path("toPay").asInt()).isEqualTo(200);
        assertThat(available(shop, listing)).isZero();
        reserve(g, listing, 1).fails(409, "NOT_ENOUGH_LEFT");
        clock.offset = Duration.ofHours(3).plusSeconds(1);
        runJob("ReservationExpiryJob", r.id());
        await(() -> available(shop, listing) == 2);
        assertThat(getAs(f, "/api/me/notifications").body().get(0).path("type").asText()).isEqualTo("RESERVATION_EXPIRED");
        postAs(shop, "/api/retailer/reservations/collect", Map.of("pickupCode", r.body().path("pickupCode").asText())).fails(409, "RESERVATION_NOT_ACTIVE");
        var again = reserve(g, listing, 1).ok();
        postAs(business("RETAILER", true), "/api/retailer/reservations/collect", Map.of("pickupCode", again.body().path("pickupCode").asText())).fails(404, "NOT_FOUND");
        postAs(shop, "/api/retailer/reservations/collect", Map.of("pickupCode", again.body().path("pickupCode").asText().toLowerCase())).ok();
        assertThat(getAs(admin(), "/api/admin/impact").ok().body().path("foodSharing").path("rescuedKg").asDouble()).isGreaterThanOrEqualTo(0.5);

        clock.offset = Duration.ofHours(8).plusSeconds(1);
        runJob("ListingEndJob", listing);
        await(() -> db.queryForObject("SELECT status FROM sharing.surplus_listing WHERE id = ?", String.class, listing).equals("ENDED"));
        reserve(f, listing, 1).fails(409, "LISTING_ENDED");
    }

    @Test
    @DisplayName("FR-26, FR-27: social families first for 30 minutes; at most two free items a day")
    void freeItems() {
        String shop = business("RETAILER", true), usual = family("U"), social = socialFamily("S");
        long a = postAs(shop, "/api/retailer/listings", bread(shop, 0, 5)).ok().id();
        long b = postAs(shop, "/api/retailer/listings", bread(shop, 0, 5)).ok().id();
        reserve(usual, a, 1).fails(409, "EARLY_ACCESS");
        reserve(social, a, 1).ok();
        var second = reserve(social, b, 1).ok();
        reserve(social, b, 1).fails(409, "FREE_LIMIT");
        postAs(social, "/api/me/reservations/" + second.id() + "/cancel", Map.of()).ok();
        reserve(social, b, 1).ok();
        clock.offset = Duration.ofMinutes(31);
        reserve(usual, a, 1).ok();
        assertThat(getAs(usual, "/api/me/reservations").ok().body()).hasSize(1);
        assertThat(getAs(usual, "/api/listings?lat=" + LAT + "&lon=" + LON).ok().body()).extracting(l -> l.path("id").asLong()).contains(a, b);
        postAs(shop, "/api/retailer/listings/" + a + "/close", Map.of()).ok();
        assertThat(getAs(usual, "/api/me/reservations").body().get(0).path("status").asText()).isEqualTo("EXPIRED");
    }
}
