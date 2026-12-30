package kz.foodcoop;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class PoolFlowTest extends IntegrationTest {

    private Reply webhook(String event, String ref, Object amount, boolean goodSignature) throws Exception {
        String body = json.writeValueAsString(Map.of("eventId", event, "providerRef", ref, "amount", amount));
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-webhook-secret".getBytes(), "HmacSHA256"));
        String signature = goodSignature ? HexFormat.of().formatHex(mac.doFinal(body.getBytes())) : "00";
        return send(post("/api/payments/webhook").contentType(MediaType.APPLICATION_JSON).content(body).header("X-Signature", signature), null);
    }

    @Test
    @DisplayName("Demo scenario: flour 50 kg, four families, one with social status, double webhook, order, delivery, hand-over, review")
    void demoScenario() throws Exception {
        String supplier = business("SUPPLIER", true), organiser = family("F1"), f2 = family("F2"), f3 = family("F3"), social = socialFamily("F4");
        long product = flour(supplier), pool = openPool(organiser, product, 50);

        var j1 = join(organiser, pool, product, 20).ok();
        var j2 = join(f2, pool, product, 15).ok();
        var j3 = join(f3, pool, product, 10).ok();
        var j4 = join(social, pool, product, 5).ok();
        assertThat(List.of(j1, j2, j3, j4)).extracting(j -> j.body().path("shareAmount").asInt()).containsExactly(6000, 4500, 3000, 1425);
        assertThat(getAs(organiser, "/api/pools/" + pool).body().path("progressPct").asInt()).as("progress counts paid shares only").isZero();
        assertThat(getAs(organiser, "/api/payments/" + ref(j1) + "/qr.png").ok().raw()).startsWith(0x89, 'P', 'N', 'G');

        // NFR-06: the same event twice, then another event for the same QR code
        assertThat(webhook("e-" + ref(j1), ref(j1), 6000, true).ok().body().path("result").asText()).isEqualTo("ACCEPTED");
        assertThat(webhook("e-" + ref(j1), ref(j1), 6000, true).ok().body().path("result").asText()).isEqualTo("DUPLICATE");
        assertThat(webhook("other-" + ref(j1), ref(j1), 6000, true).ok().body().path("result").asText()).isEqualTo("DUPLICATE");
        webhook("bad-" + ref(j2), ref(j2), 4500, false).fails(401, "SIGNATURE");
        webhook("cheap-" + ref(j2), ref(j2), 1, true).fails(400, "PAYMENT_AMOUNT");
        assertThat(getAs(organiser, "/api/pools/" + pool).body().path("progressPct").asInt()).isEqualTo(40);

        pay(f2, j2);
        pay(f3, j3);
        assertThat(poolStatus(pool)).isEqualTo("COLLECTING");
        assertThat(getAs(supplier, "/api/supplier/orders").body()).isEmpty();
        pay(social, j4);
        assertThat(poolStatus(pool)).isEqualTo("CLOSED");

        var orders = getAs(supplier, "/api/supplier/orders").ok().body();
        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).path("total").asInt()).isEqualTo(14925);
        assertThat(orders.get(0).path("items").get(0).path("qty").asInt()).isEqualTo(50);
        BigDecimal paid = db.queryForObject("SELECT sum(amount) FROM payments.payment WHERE pool_id = ? AND status = 'PAID'", BigDecimal.class, pool);
        assertThat(paid).isEqualByComparingTo("14925");

        String token = getAs(f2, "/api/me/participations").body().get(0).path("pickupToken").asText();
        postAs(organiser, "/api/pools/handover", Map.of("pickupToken", token)).fails(409, "NOT_DELIVERED");
        long order = orders.get(0).path("id").asLong();
        postAs(supplier, "/api/supplier/orders/" + order + "/deliver", Map.of()).fails(409, "ORDER_STATUS");
        postAs(supplier, "/api/supplier/orders/" + order + "/confirm", Map.of()).ok();
        postAs(supplier, "/api/supplier/orders/" + order + "/deliver", Map.of()).ok();
        assertThat(poolStatus(pool)).isEqualTo("DELIVERED");
        assertThat(getAs(f2, "/api/me/notifications").body()).extracting(n -> n.path("type").asText()).containsExactly("ORDER_READY", "POOL_CLOSED");

        postAs(f2, "/api/pools/" + pool + "/review", Map.of("rating", 5, "deliveredOnTime", true)).fails(409, "REVIEW_AFTER_COLLECTION");
        postAs(f3, "/api/pools/handover", Map.of("pickupToken", token)).fails(403, "ACCESS_DENIED");
        assertThat(postAs(organiser, "/api/pools/handover", Map.of("pickupToken", token)).ok().body().path("status").asText()).isEqualTo("COLLECTED");
        postAs(organiser, "/api/pools/handover", Map.of("pickupToken", token)).fails(409, "ALREADY_COLLECTED");

        postAs(f2, "/api/pools/" + pool + "/review", Map.of("rating", 5, "deliveredOnTime", true)).ok();
        postAs(f2, "/api/pools/" + pool + "/review", Map.of("rating", 1, "deliveredOnTime", true)).fails(409, "ALREADY_REVIEWED");
        assertThat(getAs(f3, "/api/suppliers/" + idOf(supplier) + "/rating").body().path("average").asInt()).isEqualTo(5);
        assertThat(getAs(supplier, "/api/supplier/statistics").ok().body().get(0).path("amount").asInt()).isEqualTo(14925);
        assertThat(getAs(admin(), "/api/admin/impact").ok().body().path("pools").path("familySavings").asInt()).isGreaterThanOrEqualTo(50 * 375 - 14925);
        assertThat(getAs(organiser, "/api/pools/" + pool + "/participants").ok().body()).hasSize(4);
        getAs(f3, "/api/pools/" + pool + "/participants").fails(403, "ACCESS_DENIED");
    }

    @Test
    @DisplayName("T3: 40 of 50 kg at the deadline; the stored job cancels the pool, refunds the money and returns the stock")
    void deadline() throws Exception {
        String supplier = business("SUPPLIER", true), organiser = family("O"), late = family("L");
        long product = flour(supplier);
        long pool = openPool(organiser, product, 50, pickupPoint(null, LAT), Instant.now().plusSeconds(4)).ok().id();
        var paid = join(organiser, pool, product, 30).ok();
        pay(organiser, paid);
        var unpaid = join(late, pool, product, 10).ok();
        await(() -> poolStatus(pool).equals("CANCELLED")); // no help from the test: Quartz fires by itself
        assertThat(partStatus(paid.id())).isEqualTo("REFUNDED");
        assertThat(payStatus(paid.id())).isEqualTo("REFUNDED");
        assertThat(partStatus(unpaid.id())).isEqualTo("CANCELLED");
        assertThat(getAs(organiser, "/api/products/" + product).body().path("availableQty").asInt()).isEqualTo(1000);
        assertThat(getAs(supplier, "/api/supplier/orders").body()).isEmpty();
        // money that arrives for a cancelled share goes straight back
        assertThat(webhook("late-" + ref(unpaid), ref(unpaid), 3000, true).ok().body().path("result").asText()).isEqualTo("REFUNDED");
        join(late, pool, product, 10).fails(409, "POOL_NOT_OPEN");
    }

    @Test
    @DisplayName("T6: only the remaining quantity can be taken")
    void overCommitment() {
        String supplier = business("SUPPLIER", true), organiser = family("O");
        long product = flour(supplier), pool = openPool(organiser, product, 50);
        join(organiser, pool, product, 45).ok();
        String f = family("X");
        var refused = join(f, pool, product, 6);
        refused.fails(409, "NOT_ENOUGH_LEFT");
        assertThat(refused.body().path("message").asText()).contains("5");
        join(f, pool, product, 5).ok();
        join(f, pool, product, 1).fails(409, "ALREADY_JOINED");
    }

    @Test
    @DisplayName("Ten families ask for 10 of 50 kg at the same moment: exactly five get it, and the sum is exact")
    void concurrentJoins() throws Exception {
        String supplier = business("SUPPLIER", true), organiser = family("O");
        long product = flour(supplier), pool = openPool(organiser, product, 50);
        var families = java.util.stream.IntStream.range(0, 10).mapToObj(i -> family("C" + i)).toList();
        try (var threads = Executors.newFixedThreadPool(10)) {
            var replies = threads.invokeAll(families.stream().map(f -> (Callable<Reply>) () -> join(f, pool, product, 10)).toList());
            int ok = 0;
            for (var r : replies) {
                if (r.get().status() == 201) ok++;
                else assertThat(r.get().code()).isEqualTo("NOT_ENOUGH_LEFT");
            }
            assertThat(ok).isEqualTo(5);
            // everyone pays at once, every payment is reported twice
            var pays = new java.util.ArrayList<Callable<Reply>>();
            for (var r : replies) {
                if (r.get().status() != 201) continue;
                String ref = ref(r.get());
                for (int i = 0; i < 2; i++) pays.add(() -> webhook("c-" + ref, ref, 3000, true));
            }
            for (var p : threads.invokeAll(pays)) p.get().ok();
        }
        assertThat(poolStatus(pool)).isEqualTo("CLOSED");
        var orders = getAs(supplier, "/api/supplier/orders").body();
        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).path("total").asInt()).isEqualTo(15000);
    }

    @Test
    @DisplayName("FR-20: an unpaid place is released after two hours")
    void paymentTimeout() throws Exception {
        String supplier = business("SUPPLIER", true), organiser = family("O");
        long product = flour(supplier), pool = openPool(organiser, product, 50);
        var j = join(organiser, pool, product, 50).ok();
        runJob("PaymentTimeoutJob", j.id());
        Thread.sleep(700);
        assertThat(partStatus(j.id())).as("too early, nothing changes").isEqualTo("AWAITING_PAYMENT");
        clock.offset = Duration.ofHours(2).plusSeconds(1);
        // the first manual run removed the one-off job only after its own trigger, so it is still stored
        runJob("PaymentTimeoutJob", j.id());
        await(() -> partStatus(j.id()).equals("CANCELLED"));
        join(family("N"), pool, product, 50).ok();
    }

    @Test
    @DisplayName("FR-15: leaving returns the money and the quantity; the family may join again")
    void leave() {
        String supplier = business("SUPPLIER", true), f = family("O");
        long product = flour(supplier), pool = openPool(f, product, 50);
        var j = join(f, pool, product, 20).ok();
        pay(f, j);
        postAs(family("Other"), "/api/me/participations/" + j.id() + "/leave", Map.of()).fails(404, "NOT_FOUND");
        postAs(f, "/api/me/participations/" + j.id() + "/leave", Map.of()).ok();
        assertThat(payStatus(j.id())).isEqualTo("REFUNDED");
        join(f, pool, product, 50).ok();
    }

    @Test
    @DisplayName("FR-07: the price tier of the target quantity is used and fixed; wrong pools are refused")
    void tiersAndRules() {
        String supplier = business("SUPPLIER", true), other = business("SUPPLIER", true), f = family("O");
        long product = flour(supplier, List.of(Map.of("fromQty", 60, "price", 250)));
        long point = pickupPoint(null, LAT);
        var deadline = Instant.now().plus(Duration.ofDays(1));
        long pool = openPool(f, product, 60, point, deadline).ok().id();
        assertThat(join(f, pool, product, 1).ok().body().path("shareAmount").asInt()).isEqualTo(250);
        openPool(f, product, 49, point, deadline).fails(400, "MIN_ORDER");
        openPool(f, product, 5000, point, deadline).fails(409, "STOCK");
        openPool(f, product, 60, point, Instant.now().minusSeconds(5)).fails(400, "DEADLINE_PAST");
        openPool(other, product, 60, point, deadline).fails(403, "ACCESS_DENIED");
        assertThat(getAs(f, "/api/products/" + product).body().path("availableQty").asInt()).as("refused pools take no stock").isEqualTo(940);
    }

    @Test
    @DisplayName("Both ways to open a pool: the person who hands over differs")
    void supplierPool() {
        String supplier = business("SUPPLIER", true), shop = business("RETAILER", true), f = family("F");
        long product = flour(supplier);
        long pool = openPool(supplier, product, 50, pickupPoint(idOf(shop), LAT), Instant.now().plus(Duration.ofDays(1))).ok().id();
        pay(f, join(f, pool, product, 50).ok());
        long order = getAs(supplier, "/api/supplier/orders").body().get(0).path("id").asLong();
        postAs(supplier, "/api/supplier/orders/" + order + "/confirm", Map.of()).ok();
        postAs(supplier, "/api/supplier/orders/" + order + "/deliver", Map.of()).ok();
        var token = Map.of("pickupToken", getAs(f, "/api/me/participations").body().get(0).path("pickupToken").asText());
        postAs(supplier, "/api/pools/handover", token).fails(403, "ACCESS_DENIED");
        postAs(shop, "/api/pools/handover", token).ok();
    }

    @Test
    @DisplayName("FR-10, FR-16: pools within 2 km, merge suggestion within 1 km")
    void mapAndMerge() {
        String supplier = business("SUPPLIER", true), a = family("A"), b = family("B");
        long product = flour(supplier);
        var deadline = Instant.now().plus(Duration.ofDays(1));
        double base = 40 + (next() % 1000) / 100.0; // an empty area for this test
        long near = openPool(a, product, 50, pickupPoint(null, base), deadline).ok().id();
        long close = openPool(b, product, 50, pickupPoint(null, base + 0.005), deadline).ok().id(); // about 550 m
        long far = openPool(b, product, 50, pickupPoint(null, base + 0.03), deadline).ok().id(); // about 3.3 km
        assertThat(getAs(a, "/api/pools?lat=" + base + "&lon=" + LON).ok().body()).extracting(p -> p.path("id").asLong()).containsExactly(near, close);
        assertThat(getAs(a, "/api/pools?radiusM=5000&lat=" + base + "&lon=" + LON).ok().body()).extracting(p -> p.path("id").asLong()).contains(far);
        assertThat(getAs(a, "/api/pickup-points?lat=" + base + "&lon=" + LON).ok().body()).hasSize(2);
        assertThat(getAs(a, "/api/pools/" + near + "/merge-suggestions").ok().body()).extracting(p -> p.path("poolId").asLong()).containsExactly(close);
        assertThat(getAs(a, "/api/me/notifications").body().get(0).path("type").asText()).isEqualTo("MERGE_SUGGESTED");
        getAs(a, "/api/pools?lat=51").fails(400, "VALIDATION");
        var card = getAs(a, "/api/pools?productId=" + product).ok().body().get(0).path("items").get(0);
        assertThat(card.path("savingPct").asDouble()).isEqualTo(20.0);
    }

    @Test
    void organiserCancels() {
        String supplier = business("SUPPLIER", true), f = family("O"), other = family("X");
        long product = flour(supplier), pool = openPool(f, product, 50);
        var j = join(other, pool, product, 10).ok();
        pay(other, j);
        postAs(other, "/api/pools/" + pool + "/cancel", Map.of()).fails(403, "ACCESS_DENIED");
        postAs(f, "/api/pools/" + pool + "/cancel", Map.of()).ok();
        assertThat(payStatus(j.id())).isEqualTo("REFUNDED");
        postAs(f, "/api/pools/" + pool + "/cancel", Map.of()).fails(409, "POOL_NOT_OPEN");
    }
}
