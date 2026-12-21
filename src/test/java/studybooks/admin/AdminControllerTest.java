package studybooks.admin;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import studybooks.TestcontainersConfig;
import studybooks.auth.JwtService;
import studybooks.auth.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@Transactional
@Sql("/search-universities.sql")
class AdminControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired ObjectMapper json;
    @PersistenceContext EntityManager em;

    private long adminId;
    private String admin;
    private String buyer;
    private long sale;
    private long offer;
    private long exchange;
    private long gift;

    @BeforeEach
    void setup() {
        adminId = account("Admin", "ADMIN");
        admin = bearer(adminId);
        long buyerId = account("Buyer", "USER");
        buyer = bearer(buyerId);
        sale = listing("S1");
        offer = listing("S2");
        exchange = listing("S3");
        gift = listing("S4");
        db.update("UPDATE listings SET seller_id = ? WHERE id = ?", buyerId, offer);
    }

    private long account(String name, String role) {
        return db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role,contact_text)
                VALUES (?, 'test', ?, ?, 'private-channel') RETURNING id
                """, Long.class, name + "@hcmue.edu.vn", name, role);
    }

    private String bearer(long id) {
        return "Bearer " + jwt.createAccessToken(users.findById(id).orElseThrow());
    }

    private long listing(String title) {
        return db.queryForObject("SELECT id FROM listings WHERE author = 'Nhóm kiểm thử 02' AND title = ?",
                Long.class, title);
    }

    private ResultActions moderate(long id, String action, String body) throws Exception {
        return mvc.perform(post("/api/v1/admin/listings/{id}/" + action, id)
                .header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions hide(long id) throws Exception {
        return moderate(id, "hide", "{\"reason\":\"  Tin đăng trùng  \"}");
    }

    private ResultActions request(long listingId, Long offeredId) throws Exception {
        return mvc.perform(post("/api/v1/orders").header("Authorization", buyer)
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"listingId":%d,"offeredListingId":%s,"paymentMethod":%s}
                    """.formatted(listingId, offeredId, listingId == sale ? "\"CASH\"" : "null")));
    }

    @Test
    void bothListsShowTheRightSchoolAndExchangePartiesWithoutPrivateFields() throws Exception {
        request(exchange, offer).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/admin/listings").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == " + exchange + ")].universityCodes", hasItem("TRUONGX")))
                .andExpect(jsonPath("$.data[?(@.id == " + exchange + ")].sellerName", hasItem("Người bán")))
                .andExpect(jsonPath("$.data[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$..contactText").doesNotHaveJsonPath())
                .andExpect(content().string(not(containsString("private-channel"))));
        mvc.perform(get("/api/v1/admin/orders").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.listingId == " + exchange + ")].buyerName", hasItem("Buyer")))
                .andExpect(jsonPath("$.data[?(@.listingId == " + exchange + ")].sellerName", hasItem("Người bán")))
                .andExpect(jsonPath("$.data[?(@.listingId == " + exchange + ")].offeredTitle", hasItem("S2")))
                .andExpect(jsonPath("$.data[?(@.listingId == " + exchange + ")].status", hasItem("REQUESTED")))
                .andExpect(jsonPath("$..email").doesNotHaveJsonPath())
                .andExpect(content().string(not(containsString("private-channel"))));
        assertEquals(2, db.queryForObject("""
                SELECT count(*) FROM audit_log WHERE actor_id = ? AND entity_type IN ('ADMIN_LISTINGS','ADMIN_ORDERS')
                """, Integer.class, adminId));
    }

    @Test
    void everyRouteRejectsGuestsAndOrdinaryUsersBeforeReadingTheBody() throws Exception {
        for (var req : List.of(get("/api/v1/admin/listings"), get("/api/v1/admin/orders"),
                post("/api/v1/admin/listings/{id}/hide", sale), post("/api/v1/admin/listings/{id}/unhide", sale))) {
            mvc.perform(req).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.data").doesNotExist());
            mvc.perform(req.header("Authorization", buyer)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("FORBIDDEN")).andExpect(jsonPath("$.data").doesNotExist());
        }
    }

    @Test
    void removedAdminRoleInvalidatesOldAdminAccess() throws Exception {
        db.update("UPDATE users SET role = 'USER' WHERE id = ?", adminId);
        mvc.perform(get("/api/v1/admin/orders").header("Authorization", admin)).andExpect(status().isForbidden());
        hide(sale).andExpect(status().isForbidden());
    }

    @Test
    void publicRegistrationCannotAssignAdmin() throws Exception {
        var result = mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"ordinary04@hcmue.edu.vn","displayName":"Sinh viên","password":"ordinary-test","role":"ADMIN"}
                """)).andExpect(status().isCreated()).andExpect(jsonPath("$.data.user.role").value("USER"))
                .andReturn().getResponse().getContentAsString();
        String token = json.readTree(result).path("data").path("accessToken").asText();
        assertEquals("USER", jwt.parse(token).get("role"));
        mvc.perform(get("/api/v1/admin/listings").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void hideAndRestoreAreAuditedAndAffectPublicSearchAndOrders() throws Exception {
        var search = get("/api/v1/search").param("q", "kiem thu 02");
        mvc.perform(search).andExpect(jsonPath("$.data[*].title", hasItem("S1")));
        hide(sale).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("HIDDEN_PENDING_REVIEW"));
        mvc.perform(search).andExpect(jsonPath("$.data[*].title", not(hasItem("S1"))));
        request(sale, null).andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("LISTING_NOT_AVAILABLE"));
        hide(sale).andExpect(status().isConflict());
        moderate(sale, "unhide", "{\"reason\":\"Đã kiểm tra\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));
        mvc.perform(search).andExpect(jsonPath("$.data[*].title", hasItem("S1")));
        assertEquals(List.of("AVAILABLE/HIDDEN_PENDING_REVIEW/Tin đăng trùng", "HIDDEN_PENDING_REVIEW/AVAILABLE/Đã kiểm tra"),
                db.queryForList("""
                    SELECT from_status || '/' || to_status || '/' || reason FROM audit_log
                    WHERE entity_type = 'LISTING' AND entity_id = ? AND actor_id = ? AND created_at IS NOT NULL ORDER BY id
                    """, String.class, sale, adminId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"reason\":\"   \"}", "{\"reason\":null}"})
    void missingReasonDoesNotChangeVisibility(String body) throws Exception {
        for (String action : List.of("hide", "unhide")) {
            moderate(sale, action, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_REASON"));
        }
        assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM listings WHERE id = ?", String.class, sale));
    }

    @Test
    void hiddenGiftExchangeAndOfferedBookCannotBeUsedInANewOrder() throws Exception {
        hide(gift).andExpect(status().isOk());
        request(gift, null).andExpect(status().isConflict());
        hide(offer).andExpect(status().isOk());
        request(exchange, offer).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("OFFERED_LISTING_NOT_AVAILABLE"));
        request(sale, offer).andExpect(status().isBadRequest());
        hide(exchange).andExpect(status().isOk());
        em.clear(); // Request thật chạy với persistence context mới.
        request(exchange, offer).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("LISTING_NOT_AVAILABLE"));
    }

    @Test
    void pendingExchangeProtectsBothBooksAndPreservesOrder() throws Exception {
        request(exchange, offer).andExpect(status().isCreated());
        for (long id : List.of(exchange, offer)) {
            hide(id).andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("LISTING_HAS_OPEN_ORDER"));
            assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM listings WHERE id = ?", String.class, id));
        }
        assertEquals("REQUESTED", db.queryForObject("SELECT status FROM orders WHERE listing_id = ?", String.class, exchange));
    }

    @Test
    void onlyHiddenListingsCanBeRestored() throws Exception {
        db.update("UPDATE listings SET status='COMPLETED' WHERE id=?", sale);
        hide(sale).andExpect(status().isConflict());
        moderate(sale, "unhide", "{\"reason\":\"Kiểm tra\"}").andExpect(status().isConflict());
        hide(-1).andExpect(status().isNotFound());
    }
}
