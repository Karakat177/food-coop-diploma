package kz.foodcoop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Starts the whole backend on a real PostgreSQL + PostGIS and talks to it through the REST API.
 * The database is a Testcontainers container, or an existing one if TEST_DB_URL is set.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTest.TestClock.class)
abstract class IntegrationTest {
    private static final AtomicInteger COUNTER = new AtomicInteger((int) (System.currentTimeMillis() / 1000 % 10_000_000) * 100);
    static final double LAT = 51.128, LON = 71.43;
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0};

    /** Holds the container so that it starts once for all test classes. */
    private static class Db {
        static final PostgreSQLContainer<?> CONTAINER = new PostgreSQLContainer<>(
                DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));
        static { CONTAINER.start(); }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        String url = System.getenv("TEST_DB_URL");
        if (url != null) {
            r.add("spring.datasource.url", () -> url);
        } else {
            r.add("spring.datasource.url", () -> Db.CONTAINER.getJdbcUrl());
            r.add("spring.datasource.username", () -> Db.CONTAINER.getUsername());
            r.add("spring.datasource.password", () -> Db.CONTAINER.getPassword());
        }
    }

    static class MovableClock extends Clock {
        volatile Duration offset = Duration.ZERO;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.now().plus(offset); }
    }

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        MovableClock movableClock() { return new MovableClock(); }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired Scheduler scheduler;
    @Autowired MovableClock clock;

    @BeforeEach
    void realTime() { clock.offset = Duration.ZERO; }

    record Reply(int status, JsonNode body, byte[] raw) {
        String code() { return body.path("code").asText(); }
        long id() { return body.path("id").asLong(); }
        Reply ok() {
            assertThat(status).as(body == null ? "" : body.toString()).isBetween(200, 299);
            return this;
        }
        void fails(int expected, String code) {
            assertThat(status + " " + code()).isEqualTo(expected + " " + code);
        }
    }

    Reply send(MockHttpServletRequestBuilder rq, String token) {
        try {
            if (token != null) rq.header("Authorization", "Bearer " + token);
            var res = mvc.perform(rq).andReturn().getResponse();
            byte[] raw = res.getContentAsByteArray();
            boolean isJson = res.getContentType() != null && res.getContentType().contains("json");
            return new Reply(res.getStatus(), isJson ? json.readTree(new String(raw, StandardCharsets.UTF_8)) : json.createObjectNode(), raw);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Reply getAs(String token, String url) { return send(get(url), token); }

    Reply postAs(String token, String url, Object body) {
        try {
            return send(post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)), token);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static int next() { return COUNTER.incrementAndGet(); }

    String admin() { return postAs(null, "/api/auth/login", Map.of("email", "admin@test.kz", "password", "admin-password")).ok().body.path("token").asText(); }

    static String newPhone() { return "+77%09d".formatted(next() % 1_000_000_000); }

    String family(String name) {
        String phone = newPhone();
        String code = postAs(null, "/api/auth/otp/request", Map.of("phone", phone)).ok().body.path("devCode").asText();
        String reg = postAs(null, "/api/auth/otp/verify", Map.of("phone", phone, "code", code)).ok().body.path("registrationToken").asText();
        return postAs(null, "/api/auth/register/family", Map.of("registrationToken", reg, "name", name, "districtId", 1, "building", "1", "familySize", 4))
                .ok().body.path("token").asText();
    }

    long idOf(String token) { return getAs(token, "/api/me").ok().id(); }

    String socialFamily(String name) {
        String token = family(name);
        send(multipart("/api/me/social-application").file(new MockMultipartFile("document", "doc.png", "image/png", PNG)).param("category", "LARGE_FAMILY"), token).ok();
        long user = idOf(token);
        long application = db.queryForObject("SELECT id FROM users.social_status_application WHERE user_id = ?", Long.class, user);
        postAs(admin(), "/api/admin/social-applications/" + application + "/approve", Map.of()).ok();
        return token;
    }

    String business(String role, boolean approved) {
        String token = postAs(null, "/api/auth/register/business", Map.of("role", role, "companyName", role + next(), "email", "b" + next() + "@test.kz",
                "password", "password1")).ok().body.path("token").asText();
        if (approved) postAs(admin(), "/api/admin/users/" + idOf(token) + "/approve", Map.of()).ok();
        return token;
    }

    /** Flour at 300 per kg, at least 50 kg, 5 % social discount, retail price 375. */
    long flour(String supplier, List<Map<String, Object>> tiers) {
        return postAs(supplier, "/api/supplier/products", Map.ofEntries(Map.entry("nameKk", "Бидай ұны"), Map.entry("nameRu", "Мука пшеничная"),
                Map.entry("category", "grains"), Map.entry("unit", "KG"), Map.entry("ssfp", true), Map.entry("wholesalePrice", 300),
                Map.entry("minOrderQty", 50), Map.entry("availableQty", 1000), Map.entry("retailReferencePrice", 375),
                Map.entry("socialDiscountPct", 5), Map.entry("tiers", tiers))).ok().id();
    }

    long flour(String supplier) { return flour(supplier, List.of()); }

    long pickupPoint(Long responsible, double lat) {
        var body = new java.util.HashMap<String, Object>(Map.of("name", "P", "address", "Addr", "openingHours", "9-18", "districtId", 1, "lat", lat, "lon", LON));
        body.put("responsibleUserId", responsible);
        return postAs(admin(), "/api/admin/pickup-points", body).ok().id();
    }

    Reply openPool(String token, long product, Object qty, long point, Instant deadline) {
        return postAs(token, "/api/pools", Map.of("items", List.of(Map.of("productId", product, "qty", qty)), "pickupPointId", point,
                "deadline", deadline, "expectedDeliveryDate", LocalDate.now().plusDays(10)));
    }

    long openPool(String token, long product, Object qty) {
        return openPool(token, product, qty, pickupPoint(null, LAT), Instant.now().plus(Duration.ofDays(3))).ok().id();
    }

    Reply join(String token, long pool, long product, Object qty) {
        return postAs(token, "/api/pools/" + pool + "/join", Map.of("items", List.of(Map.of("productId", product, "qty", qty))));
    }

    static String ref(Reply join) { return join.body.path("payment").path("providerRef").asText(); }

    void pay(String token, Reply join) {
        assertThat(postAs(token, "/api/payments/" + ref(join) + "/sandbox-pay", Map.of()).ok().body.path("result").asText()).isEqualTo("ACCEPTED");
    }

    String poolStatus(long pool) { return db.queryForObject("SELECT status FROM pools.pool WHERE id = ?", String.class, pool); }

    String partStatus(long id) { return db.queryForObject("SELECT status FROM pools.participation WHERE id = ?", String.class, id); }

    String payStatus(long part) { return db.queryForObject("SELECT status FROM payments.payment WHERE participation_id = ?", String.class, part); }

    /** Runs a stored Quartz job now instead of waiting for its time. */
    void runJob(String type, long id) throws Exception { scheduler.triggerJob(JobKey.jobKey(String.valueOf(id), type)); }

    static void await(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 150; i++) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(100);
        }
        throw new AssertionError("Condition was not met in 15 s");
    }
}
