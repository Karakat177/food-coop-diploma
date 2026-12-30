package kz.foodcoop;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

class AccessTest extends IntegrationTest {

    @Test
    @DisplayName("FR-01: three wrong codes block the number for five minutes, also for a new code")
    void otp() {
        String phone = newPhone();
        String code = postAs(null, "/api/auth/otp/request", Map.of("phone", phone)).ok().body().path("devCode").asText();
        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 3; i++) postAs(null, "/api/auth/otp/verify", Map.of("phone", phone, "code", wrong)).fails(400, "OTP_WRONG");
        postAs(null, "/api/auth/otp/verify", Map.of("phone", phone, "code", code)).fails(429, "OTP_BLOCKED");
        postAs(null, "/api/auth/otp/request", Map.of("phone", phone)).fails(429, "OTP_BLOCKED");
        clock.offset = Duration.ofMinutes(5).plusSeconds(1);
        String fresh = postAs(null, "/api/auth/otp/request", Map.of("phone", phone)).ok().body().path("devCode").asText();
        String reg = postAs(null, "/api/auth/otp/verify", Map.of("phone", phone, "code", fresh)).ok().body().path("registrationToken").asText();
        postAs(null, "/api/auth/otp/verify", Map.of("phone", phone, "code", fresh)).fails(400, "OTP_WRONG"); // works once
        getAs(reg, "/api/me").fails(401, "UNAUTHORIZED"); // a registration token gives no access
    }

    @Test
    @DisplayName("FR-02, FR-32: an unapproved supplier cannot publish; a blocked one is stopped at once")
    void approval() {
        String supplier = business("SUPPLIER", false);
        var product = Map.of("nameKk", "Қант", "nameRu", "Сахар", "category", "sugar", "unit", "KG", "wholesalePrice", 400, "minOrderQty", 10, "availableQty", 100);
        postAs(supplier, "/api/supplier/products", product).fails(403, "ACCESS_DENIED");
        long id = idOf(supplier);
        postAs(admin(), "/api/admin/users/" + id + "/approve", Map.of()).ok();
        postAs(supplier, "/api/supplier/products", product).ok();
        postAs(admin(), "/api/admin/users/" + id + "/block", Map.of()).ok();
        getAs(supplier, "/api/me").fails(401, "UNAUTHORIZED");
        String email = db.queryForObject("SELECT email FROM users.app_user WHERE id = ?", String.class, id);
        postAs(null, "/api/auth/login", Map.of("email", email, "password", "password1")).fails(403, "ACCOUNT_BLOCKED");
        postAs(null, "/api/auth/login", Map.of("email", email, "password", "nope")).fails(401, "BAD_CREDENTIALS");
        assertThat(db.queryForObject("SELECT password_hash FROM users.app_user WHERE id = ?", String.class, id)).startsWith("$2a$");
    }

    @Test
    void nobodyRegistersAsAdministrator() {
        postAs(null, "/api/auth/register/business", Map.of("role", "ADMIN", "companyName", "X", "email", "x" + next() + "@x.kz", "password", "password1"))
                .fails(400, "VALIDATION");
    }

    @Test
    @DisplayName("NFR-05: status documents are open to administrators only")
    void documents() {
        String f = family("Doc");
        send(multipart("/api/me/social-application").file(new MockMultipartFile("document", "a.pdf", "application/pdf", "hello".getBytes())).param("category", "TSA_RECIPIENT"), f)
                .fails(400, "FILE_TYPE"); // the content is checked, not the name
        send(multipart("/api/me/social-application").file(new MockMultipartFile("document", "a.pdf", "application/pdf", "%PDF-1.4 x".getBytes())).param("category", "TSA_RECIPIENT"), f).ok();
        long id = db.queryForObject("SELECT id FROM users.social_status_application WHERE user_id = ?", Long.class, idOf(f));
        String url = "/api/admin/social-applications/" + id + "/document";
        getAs(f, url).fails(403, "ACCESS_DENIED");
        getAs(business("SUPPLIER", true), url).fails(403, "ACCESS_DENIED");
        getAs(null, url).fails(401, "UNAUTHORIZED");
        assertThat(getAs(admin(), url).ok().raw()).startsWith('%', 'P', 'D', 'F');
        String key = db.queryForObject("SELECT document_key FROM users.social_status_application WHERE id = ?", String.class, id);
        assertThat(getAs(null, "/api/files/photos/" + key.substring(key.indexOf('/') + 1)).status()).isEqualTo(404);
        postAs(admin(), "/api/admin/social-applications/" + id + "/reject", Map.of("reason", "Не читается")).ok();
        postAs(admin(), "/api/admin/social-applications/" + id + "/approve", Map.of()).fails(409, "ALREADY_DECIDED");
        var me = getAs(f, "/api/me").body();
        assertThat(me.path("socialStatus").asText()).isEqualTo("NONE");
        assertThat(me.path("socialRejectReason").asText()).isEqualTo("Не читается");
    }

    @Test
    @DisplayName("FR-08, NFR-01: search in both languages; errors in the language of the client")
    void searchAndLanguage() {
        String supplier = business("SUPPLIER", true);
        long product = flour(supplier), supplierId = idOf(supplier);
        String f = family("S");
        for (String q : new String[]{"мука", "ұны", "МУКА"}) {
            assertThat(send(get("/api/products").param("q", q).param("supplierId", "" + supplierId).param("ssfpOnly", "true"), f).ok().body())
                    .extracting(p -> p.path("id").asLong()).containsExactly(product);
        }
        assertThat(send(get("/api/products").param("q", "%").param("supplierId", "" + supplierId), f).ok().body()).isEmpty();
        assertThat(send(get("/api/products").param("category", "grains").param("maxPrice", "299").param("supplierId", "" + supplierId), f).ok().body()).isEmpty();
        assertThat(send(get("/api/products/0").header("Accept-Language", "kk"), f).body().path("message").asText()).isEqualTo("Табылмады");
        assertThat(send(get("/api/products/0").header("Accept-Language", "ru"), f).body().path("message").asText()).isEqualTo("Не найдено");
        assertThat(send(post("/api/pools").contentType(MediaType.APPLICATION_JSON).content("{oops"), f).status()).isEqualTo(400);
        assertThat(getAs(f, "/api/nothing").status()).isEqualTo(404);
        assertThat(getAs(null, "/v3/api-docs").ok().body().path("paths").size()).isGreaterThan(40);
    }

    @Test
    void supplierEditsOnlyOwnProducts() throws Exception {
        String supplier = business("SUPPLIER", true), other = business("SUPPLIER", true);
        long product = flour(supplier);
        String body = json.writeValueAsString(Map.of("nameKk", "Ұн", "nameRu", "Мука", "category", "grains", "unit", "KG", "wholesalePrice", 310,
                "minOrderQty", 50, "availableQty", 500, "tiers", java.util.List.of(Map.of("fromQty", 100, "price", 290))));
        send(put("/api/supplier/products/" + product).contentType(MediaType.APPLICATION_JSON).content(body), other).fails(404, "NOT_FOUND");
        assertThat(send(put("/api/supplier/products/" + product).contentType(MediaType.APPLICATION_JSON).content(body), supplier).ok()
                .body().path("tiers")).hasSize(1);
        send(put("/api/supplier/products/" + product).contentType(MediaType.APPLICATION_JSON).content(body.replace("290", "400")), supplier).fails(400, "TIERS_ORDER");
        send(delete("/api/supplier/products/" + product), supplier).ok();
        getAs(supplier, "/api/products/" + product).fails(404, "NOT_FOUND");
    }
}
