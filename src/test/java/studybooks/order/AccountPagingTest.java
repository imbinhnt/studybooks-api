package studybooks.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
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
class AccountPagingTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired ObjectMapper json;

    private long account(String name) {
        return db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role)
                VALUES (?, 'test', ?, 'USER') RETURNING id
                """, Long.class, name + "@hcmue.edu.vn", name);
    }

    @Test
    void ordersListingsNotificationsPageWithTotalsAndFilters() throws Exception {
        long seller = account("PagingSeller");
        long buyer = account("PagingBuyer");
        String token = "Bearer " + jwt.createAccessToken(users.findById(seller).orElseThrow());
        for (int i = 0; i < 7; i++) {
            long listing = db.queryForObject("""
                    INSERT INTO listings(seller_id, price_vnd, condition_grade, type, title, status)
                    VALUES (?, 50000, 'GOOD', 'SELL', ?, ?) RETURNING id
                    """, Long.class, seller, "Paging " + i, i < 5 ? "AVAILABLE" : "WITHDRAWN");
            long order = db.queryForObject("""
                    INSERT INTO orders(listing_id, buyer_id, seller_id, price_vnd, status,
                                       expires_at, reserved_until)
                    VALUES (?,?,?,50000,?,now() + interval '1 day',now() + interval '1 day')
                    RETURNING id
                    """, Long.class, listing, buyer, seller, i < 4 ? "COMPLETED" : "REQUESTED");
            db.update("""
                    INSERT INTO notifications(recipient_id, type, order_id, message, is_read)
                    VALUES (?, 'ORDER_REQUESTED', ?, 'Thong bao', ?)
                    """, seller, order, i >= 5);
        }

        Set<Long> seen = new HashSet<>();
        for (int page = 0; page < 2; page++) {
            String body = mvc.perform(get("/api/v1/me/sales?page=" + page + "&size=5")
                            .header("Authorization", token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.meta.total").value(7))
                    .andExpect(jsonPath("$.meta.totalPages").value(2))
                    .andReturn().getResponse().getContentAsString();
            JsonNode data = json.readTree(body).path("data");
            data.forEach(node -> seen.add(node.path("id").asLong()));
        }
        assertEquals(7, seen.size());

        mvc.perform(get("/api/v1/me/sales?status=COMPLETED&size=5").header("Authorization", token))
                .andExpect(jsonPath("$.meta.total").value(4))
                .andExpect(jsonPath("$.data.length()").value(4));
        // Bo loc OPEN cua o Don dang xu ly: 7 don den gom 4 hoan tat, 3 dang xu ly.
        mvc.perform(get("/api/v1/me/sales?status=OPEN&size=5").header("Authorization", token))
                .andExpect(jsonPath("$.meta.total").value(3));
        mvc.perform(get("/api/v1/me/summary").header("Authorization", token))
                .andExpect(jsonPath("$.data.openOrders").value(3));
        mvc.perform(get("/api/v1/me/listings?status=AVAILABLE&size=3&page=1")
                        .header("Authorization", token))
                .andExpect(jsonPath("$.meta.total").value(5))
                .andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(get("/api/v1/me/notifications?status=UNREAD&size=5")
                        .header("Authorization", token))
                .andExpect(jsonPath("$.meta.total").value(5))
                .andExpect(jsonPath("$.meta.unreadCount").value(5));
        mvc.perform(get("/api/v1/me/summary").header("Authorization", token))
                .andExpect(jsonPath("$.data.completedOrders").value(4))
                .andExpect(jsonPath("$.data.waitingSales").value(3))
                .andExpect(jsonPath("$.data.awaitingHandover").value(0))
                .andExpect(jsonPath("$.data.disputed").value(0));
        db.update("""
                INSERT INTO listings(seller_id, price_vnd, condition_grade, type, title, status, expires_at)
                VALUES (?, 50000, 'GOOD', 'SELL', 'Paging expired', 'AVAILABLE',
                        now() - interval '1 day')
                """, seller);
        mvc.perform(get("/api/v1/me/listings?status=EXPIRED&size=5")
                        .header("Authorization", token))
                .andExpect(jsonPath("$.meta.total").value(1));
        // Dang trong loai tin het han: 5 tin AVAILABLE goc, tin het han khong tinh.
        mvc.perform(get("/api/v1/me/listings?status=AVAILABLE&size=50")
                        .header("Authorization", token))
                .andExpect(jsonPath("$.meta.total").value(5));
        // Trang vuot cuoi: rong nhung tong dung.
        mvc.perform(get("/api/v1/me/sales?page=9&size=5").header("Authorization", token))
                .andExpect(jsonPath("$.meta.total").value(7))
                .andExpect(jsonPath("$.data.length()").value(0));
    }
}
