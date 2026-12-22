package studybooks.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@Transactional
@Sql("/search-universities.sql")
class HonorServiceTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired HonorService honor;

    private long account(String name) {
        return db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role)
                VALUES (?, 'test', ?, 'USER') RETURNING id
                """, Long.class, name + "@hcmue.edu.vn", name);
    }

    private long listing(String title, long seller, String type) {
        return db.queryForObject("""
                INSERT INTO listings(seller_id, price_vnd, condition_grade, type, title, status)
                VALUES (?, ?, 'GOOD', ?, ?, 'COMPLETED') RETURNING id
                """, Long.class, seller, "GIFT".equals(type) ? 0 : 50000, type, title);
    }

    private long order(long listingId, long buyer, long seller, String status) {
        return db.queryForObject("""
                INSERT INTO orders(listing_id, buyer_id, seller_id, price_vnd, status,
                                   expires_at, reserved_until)
                VALUES (?,?,?,50000,?,now() + interval '1 day',now() + interval '1 day')
                RETURNING id
                """, Long.class, listingId, buyer, seller, status);
    }

    private void rating(long orderId, long rater, long ratee, int stars) {
        db.update("INSERT INTO ratings(order_id, rater_id, ratee_id, stars) VALUES (?,?,?,?)",
                orderId, rater, ratee, stars);
    }

    @Test
    void badgeNeedsCappedCompletedRatingRateAndNoDispute() throws Exception {
        long member = account("HonorMember");
        long p1 = account("PartnerOne");
        long p2 = account("PartnerTwo");
        long p3 = account("PartnerThree");
        long sale = listing("S1", member, "SELL");

        // 6 don hoan tat nhung chi 2 doi tac: tinh gioi han 2+2=4, chua du 5.
        for (int i = 0; i < 3; i++) {
            long o1 = order(listing("S1", member, "SELL"), p1, member, "COMPLETED");
            long o2 = order(listing("S1", member, "SELL"), p2, member, "COMPLETED");
            if (i < 2) {
                rating(o1, p1, member, 5);
                rating(o2, p2, member, 5);
            }
        }
        assertFalse(honor.isTrusted(member));

        // Them doi tac thu ba: gioi han thanh 5, ti le 7/7, du dieu kien.
        long o3 = order(listing("S1", member, "SELL"), p3, member, "COMPLETED");
        rating(o3, p3, member, 4);
        assertTrue(honor.isTrusted(member));

        // Don tranh chap dang mo lam mat huy hieu.
        order(listing("S1", member, "SELL"), p1, member, "DISPUTED");
        assertFalse(honor.isTrusted(member));

        mvc.perform(get("/api/v1/honor"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.criteria.minCappedCompleted").value(5))
                .andExpect(jsonPath("$.data.criteria.partnerCap").value(2))
                .andExpect(jsonPath("$.data.semester").doesNotExist());
    }

    @Test
    void giversBoardCapsRepeatPartner() {
        long giver = account("HonorGiver");
        long receiver = account("HonorReceiver");
        long gift = listing("S4", giver, "GIFT");
        for (int i = 0; i < 3; i++) {
            order(listing("S4", giver, "GIFT"), receiver, giver, "COMPLETED");
        }
        var board = honor.board(null);
        var entry = board.givers().stream()
                .filter(e -> e.userId() == giver).findFirst().orElseThrow();
        assertEquals(2, entry.cappedGifts());
    }

    @Test
    void testAccountsHiddenFromBoards() {
        long giver = account("QA16R10 Giver");
        long receiver = account("HonorReceiver2");
        order(listing("S4", giver, "GIFT"), receiver, giver, "COMPLETED");
        var board = honor.board(null);
        assertTrue(board.givers().stream().noneMatch(e -> e.userId() == giver));
        var byFaculty = honor.board("Khoa Công nghệ thông tin");
        assertTrue(byFaculty.givers().stream().allMatch(
                e -> "Khoa Công nghệ thông tin".equals(e.facultyName())));
    }
}
