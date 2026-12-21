package studybooks.notification;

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
class NotificationControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired ObjectMapper json;

    private long sellerId;
    private String seller;
    private String buyer;
    private String other;
    private long sale;

    @BeforeEach
    void setup() {
        sellerId = db.queryForObject(
                "SELECT id FROM users WHERE email = 'school-search@student.hcmue.edu.vn'", Long.class);
        db.update("UPDATE users SET contact_text = 'private-channel' WHERE id = ?", sellerId);
        seller = bearer(sellerId);
        buyer = bearer(account("Buyer"));
        other = bearer(account("Other"));
        sale = db.queryForObject(
                "SELECT id FROM listings WHERE author = 'Nhóm kiểm thử 02' AND title = 'S1'", Long.class);
    }

    private long account(String name) {
        return db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role,contact_text)
                VALUES (?, 'test', ?, 'USER', 'private-channel') RETURNING id
                """, Long.class, name + "@hcmue.edu.vn", name);
    }

    private String bearer(long id) {
        return "Bearer " + jwt.createAccessToken(users.findById(id).orElseThrow());
    }

    private long requestSale(String token) throws Exception {
        String body = mvc.perform(post("/api/v1/orders").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":%d,\"paymentMethod\":\"CASH\"}".formatted(sale)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("data").path("id").asLong();
    }

    private ResultActions notifications(String token) throws Exception {
        return mvc.perform(get("/api/v1/me/notifications").header("Authorization", token));
    }

    private int count(String type) {
        // Chỉ đếm thông báo của tin S1 trong test này, tránh dữ liệu test khác đã commit.
        return db.queryForObject("""
                SELECT count(*) FROM notifications n JOIN orders o ON o.id = n.order_id
                WHERE n.type = ? AND o.listing_id = ?
                """, Integer.class, type, sale);
    }

    @Test
    void newRequestNotifiesSellerOnlyWithoutContactInfo() throws Exception {
        requestSale(buyer);
        notifications(seller).andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.unreadCount").value(1))
                .andExpect(jsonPath("$.data[0].type").value("ORDER_REQUESTED"))
                .andExpect(jsonPath("$.data[0].title").value("S1"))
                .andExpect(jsonPath("$.data[0].read").value(false))
                .andExpect(content().string(not(containsString("private-channel"))));
        notifications(buyer).andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.unreadCount").value(0))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void idempotentReplayDoesNotDuplicateNotification() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/v1/orders").header("Authorization", buyer)
                            .header("Idempotency-Key", "task05-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"listingId\":%d,\"paymentMethod\":\"CASH\"}".formatted(sale)))
                    .andExpect(status().isCreated());
        }
        assertEquals(1, count("ORDER_REQUESTED"));
    }

    @Test
    void acceptNotifiesBuyerAutoRejectsOthersAndSecondAcceptDoesNotDuplicate() throws Exception {
        long accepted = requestSale(buyer);
        requestSale(other);
        mvc.perform(post("/api/v1/orders/{id}/accept", accepted).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        notifications(buyer).andExpect(jsonPath("$.data[*].type", hasItem("ORDER_ACCEPTED")));
        notifications(other).andExpect(jsonPath("$.data[*].type", hasItem("ORDER_REJECTED")));
        mvc.perform(post("/api/v1/orders/{id}/accept", accepted).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        assertEquals(1, count("ORDER_ACCEPTED"));
        assertEquals(1, count("ORDER_REJECTED"));
    }

    @Test
    void rejectNotifiesBuyer() throws Exception {
        long orderId = requestSale(buyer);
        mvc.perform(post("/api/v1/orders/{id}/reject", orderId).header("Authorization", seller))
                .andExpect(status().isOk());
        notifications(buyer).andExpect(jsonPath("$.meta.unreadCount").value(1))
                .andExpect(jsonPath("$.data[0].type").value("ORDER_REJECTED"));
    }

    @Test
    void completionNotifiesBothParties() throws Exception {
        long orderId = requestSale(buyer);
        mvc.perform(post("/api/v1/orders/{id}/accept", orderId).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/{id}/confirm-handover", orderId).header("Authorization", buyer))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/{id}/confirm-handover", orderId).header("Authorization", seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("COMPLETED"));
        notifications(buyer).andExpect(jsonPath("$.data[*].type", hasItem("ORDER_COMPLETED")));
        notifications(seller).andExpect(jsonPath("$.data[*].type", hasItem("ORDER_COMPLETED")));
        assertEquals(2, count("ORDER_COMPLETED"));
    }

    @Test
    void markReadDecreasesUnreadAndOthersCannotTouchIt() throws Exception {
        requestSale(buyer);
        long notificationId = db.queryForObject(
                "SELECT id FROM notifications WHERE recipient_id = ?", Long.class, sellerId);
        notifications(other).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(post("/api/v1/me/notifications/{id}/read", notificationId)
                        .header("Authorization", other))
                .andExpect(status().isNotFound());
        notifications(seller).andExpect(jsonPath("$.meta.unreadCount").value(1));
        mvc.perform(post("/api/v1/me/notifications/{id}/read", notificationId)
                        .header("Authorization", seller))
                .andExpect(status().isOk()).andExpect(jsonPath("$.meta.unreadCount").value(0));
        notifications(seller).andExpect(jsonPath("$.data[0].read").value(true));
        mvc.perform(post("/api/v1/me/notifications/read-all").header("Authorization", seller))
                .andExpect(status().isOk()).andExpect(jsonPath("$.meta.unreadCount").value(0));
    }

    @Test
    void guestsGet401() throws Exception {
        mvc.perform(get("/api/v1/me/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/me/notifications/1/read")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/me/notifications/read-all")).andExpect(status().isUnauthorized());
    }
}
