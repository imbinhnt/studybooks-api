package studybooks.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import studybooks.TestcontainersConfig;
import studybooks.auth.JwtService;
import studybooks.auth.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@Transactional
@Sql("/search-universities.sql")
class AdminDisputeTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;

    private long adminId;
    private String admin;
    private String ordinary;
    private long buyerId;
    private long sellerId;

    @BeforeEach
    void setup() {
        adminId = account("DisputeAdmin", "ADMIN");
        admin = bearer(adminId);
        buyerId = account("DisputeBuyer", "USER");
        sellerId = account("DisputeSeller", "USER");
        ordinary = bearer(buyerId);
    }

    private long account(String name, String role) {
        return db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role)
                VALUES (?, 'test', ?, ?) RETURNING id
                """, Long.class, name + "@hcmue.edu.vn", name, role);
    }

    private String bearer(long id) {
        return "Bearer " + jwt.createAccessToken(users.findById(id).orElseThrow());
    }

    private long listing(String title, long seller, String status) {
        long id = db.queryForObject("SELECT id FROM listings WHERE author = 'Nhóm kiểm thử 02' AND title = ?",
                Long.class, title);
        db.update("UPDATE listings SET seller_id = ?, status = ? WHERE id = ?", seller, status, id);
        return id;
    }

    private long disputedOrder(long listingId, Long offeredId) {
        long orderId = db.queryForObject("""
                INSERT INTO orders(listing_id, offered_listing_id, buyer_id, seller_id, price_vnd,
                                   top_up_vnd, payment_method, status, expires_at, reserved_until)
                VALUES (?,?,?,?,100000,0,'BANK_TRANSFER','DISPUTED',now() + interval '1 day', now() + interval '1 day')
                RETURNING id
                """, Long.class, listingId, offeredId, buyerId, sellerId);
        db.update("""
                INSERT INTO payments(order_id, method, amount_vnd, status)
                VALUES (?, 'BANK_TRANSFER', 100000, 'CONFIRMED_BY_SELLER')
                """, orderId);
        db.update("""
                INSERT INTO audit_log(entity_type, entity_id, from_status, to_status, actor_id, reason)
                VALUES ('ORDER', ?, 'AWAITING_HANDOVER', 'DISPUTED', NULL,
                        'Da thu tien nhung qua han ban giao')
                """, orderId);
        return orderId;
    }

    private void resolve(long orderId, String outcome, String reason) throws Exception {
        mvc.perform(post("/api/v1/admin/disputes/" + orderId + "/resolve")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"" + outcome + "\",\"reason\":\"" + reason + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(outcome));
    }

    @Test
    void resolveCompletedOpensRatingNotifiesBothAndBlocksSecondResolve() throws Exception {
        long listingId = listing("S1", sellerId, "IN_TRANSACTION");
        long orderId = disputedOrder(listingId, null);

        mvc.perform(get("/api/v1/admin/disputes").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(orderId))
                .andExpect(jsonPath("$.data[0].paymentStatus").value("CONFIRMED_BY_SELLER"))
                .andExpect(jsonPath("$.data[0].disputeReason").value("Da thu tien nhung qua han ban giao"));
        mvc.perform(get("/api/v1/admin/disputes/" + orderId).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timeline[0].status").value("DISPUTED"));

        resolve(orderId, "COMPLETED", "Ảnh bàn giao chứng minh sách đã giao");
        assertEquals("COMPLETED", db.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, orderId));
        assertEquals("COMPLETED", db.queryForObject(
                "SELECT status FROM listings WHERE id = ?", String.class, listingId));
        assertEquals(2, db.queryForObject(
                "SELECT count(*) FROM notifications WHERE order_id = ? AND type = 'ORDER_COMPLETED'",
                Integer.class, orderId));
        assertEquals(1, db.queryForObject(
                "SELECT count(*) FROM audit_log WHERE entity_type = 'ORDER' AND entity_id = ? "
                        + "AND from_status = 'DISPUTED' AND to_status = 'COMPLETED' AND actor_id = ? "
                        + "AND reason LIKE '%Ảnh bàn giao chứng minh%'",
                Integer.class, orderId, adminId));

        // Ket luan lan hai bi 409, khong doi du lieu.
        mvc.perform(post("/api/v1/admin/disputes/" + orderId + "/resolve")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"CANCELLED\",\"reason\":\"Đổi ý\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ORDER_NOT_DISPUTED"));

        // Hoan tat mo danh gia cho nguoi mua.
        mvc.perform(post("/api/v1/orders/" + orderId + "/rating")
                        .header("Authorization", ordinary)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stars\":5,\"comment\":\"Đã nhận sách\"}"))
                .andExpect(status().isCreated());

        // Ly do hien trong dong thoi gian cua hai ben.
        mvc.perform(get("/api/v1/orders/" + orderId + "/timeline")
                        .header("Authorization", ordinary))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.status == 'COMPLETED')].reason",
                        org.hamcrest.Matchers.hasItem("Ảnh bàn giao chứng minh sách đã giao")));
    }

    @Test
    void resolveCancelledReleasesBothListingsUnsuspendsAndBlocksRating() throws Exception {
        long main = listing("S3", sellerId, "IN_TRANSACTION");
        long offered = listing("S2", buyerId, "IN_TRANSACTION");
        long orderId = disputedOrder(main, offered);
        long suspended = db.queryForObject("""
                INSERT INTO orders(listing_id, buyer_id, seller_id, price_vnd, status, expires_at, reserved_until)
                VALUES (?,?,?,50000,'SUSPENDED',now() + interval '1 day', now() + interval '1 day') RETURNING id
                """, Long.class, offered, sellerId, buyerId);

        resolve(orderId, "CANCELLED", "Sách chưa được giao, hai bên tự hoàn tiền ngoài hệ thống");
        assertEquals("CANCELLED", db.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, orderId));
        assertEquals("AVAILABLE", db.queryForObject(
                "SELECT status FROM listings WHERE id = ?", String.class, main));
        assertEquals("AVAILABLE", db.queryForObject(
                "SELECT status FROM listings WHERE id = ?", String.class, offered));
        assertEquals("REQUESTED", db.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, suspended));
        assertEquals(2, db.queryForObject(
                "SELECT count(*) FROM notifications WHERE order_id = ? AND type = 'ORDER_CANCELLED'",
                Integer.class, orderId));

        mvc.perform(post("/api/v1/orders/" + orderId + "/rating")
                        .header("Authorization", ordinary)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stars\":1,\"comment\":\"Không nhận được sách\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void onlyAdminCanListAndResolveAndReasonIsRequired() throws Exception {
        long listingId = listing("S4", sellerId, "IN_TRANSACTION");
        long orderId = disputedOrder(listingId, null);

        mvc.perform(get("/api/v1/admin/disputes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/disputes").header("Authorization", ordinary))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/disputes/" + orderId + "/resolve")
                        .header("Authorization", ordinary)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"COMPLETED\",\"reason\":\"Tự kết luận\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/disputes/" + orderId + "/resolve")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"COMPLETED\",\"reason\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REASON"));
        assertEquals("DISPUTED", db.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, orderId));
    }
}
