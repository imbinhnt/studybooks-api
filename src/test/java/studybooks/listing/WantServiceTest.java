package studybooks.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class WantServiceTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired WantService wants;

    private long account(String name) {
        return db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role)
                VALUES (?, 'test', ?, 'USER') RETURNING id
                """, Long.class, name + "@hcmue.edu.vn", name);
    }

    private String token(long userId) {
        return "Bearer " + jwt.createAccessToken(users.findById(userId).orElseThrow());
    }

    private long courseId() {
        return db.queryForObject(
                "SELECT id FROM courses WHERE code = 'COMP1015' ORDER BY id LIMIT 1", Long.class);
    }

    private long listing(long seller, long price, String type) {
        long id = db.queryForObject("""
                INSERT INTO listings(seller_id, price_vnd, condition_grade, type, title, status)
                VALUES (?, ?, 'GOOD', ?, 'Sach khop nhu cau', 'AVAILABLE') RETURNING id
                """, Long.class, seller, price, type);
        db.update("INSERT INTO listing_courses(listing_id, course_id) VALUES (?, ?)",
                id, courseId());
        return id;
    }

    private void createWant(long user, String body) throws Exception {
        mvc.perform(post("/api/v1/me/wants").header("Authorization", token(user))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void wantLifecycleDemandThresholdAndMatchNotifications() throws Exception {
        long seller = account("WantSeller");
        long w1 = account("WanterOne");
        long w2 = account("WanterTwo");
        long w3 = account("WanterThree");
        long cheap = listing(seller, 50000, "SELL");
        listing(seller, 200000, "SELL");

        String body = """
                {"universityCode":"HCMUE","courseCode":"COMP1015","wantedType":"SELL",
                 "maxPriceVnd":100000,"note":"Can sach de on thi"}
                """;
        createWant(w1, body);
        // Trung nhu cau bi chan ro.
        mvc.perform(post("/api/v1/me/wants").header("Authorization", token(w1))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("WANT_ALREADY_EXISTS"));
        // Ghi chu chua lien he bi chan.
        mvc.perform(post("/api/v1/me/wants").header("Authorization", token(w2))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("Can sach de on thi", "Lien he 0901234567")))
                .andExpect(status().isBadRequest());

        // Duoi nguong 3: bang nhu cau khong hien mon.
        mvc.perform(get("/api/v1/demand")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        createWant(w2, body);
        createWant(w3, body);
        mvc.perform(get("/api/v1/demand")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].courseCode").value("COMP1015"))
                .andExpect(jsonPath("$.data[0].seekers").value(3));

        // Chu tin khop nhan thong bao khong danh tinh, moi nhu cau mot lan.
        Long sellerNotifs = db.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE recipient_id = ? AND type = 'WANT_DEMAND'",
                Long.class, seller);
        assertEquals(3L, sellerNotifs);

        // Tin moi khop gia: nguoi tim nhan dung mot thong bao, goi lai khong trung.
        long fresh = listing(seller, 80000, "SELL");
        wants.onListingAvailable(fresh);
        wants.onListingAvailable(fresh);
        Long wanterNotifs = db.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE recipient_id = ? AND type = 'WANT_MATCH'",
                Long.class, w1);
        assertEquals(1L, wanterNotifs);
        // Tin vuot gia toi da khong thong bao.
        long pricey = listing(seller, 300000, "SELL");
        wants.onListingAvailable(pricey);
        wanterNotifs = db.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE recipient_id = ? AND type = 'WANT_MATCH'",
                Long.class, w1);
        assertEquals(1L, wanterNotifs);

        // Khach khong dang duoc, nguoi khac khong rut duoc nhu cau cua minh.
        mvc.perform(post("/api/v1/me/wants").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        long wantId = db.queryForObject(
                "SELECT id FROM book_wants WHERE user_id = ?", Long.class, w1);
        mvc.perform(post("/api/v1/me/wants/" + wantId + "/withdraw")
                        .header("Authorization", token(w2)))
                .andExpect(status().isNotFound());

        // Don hoan tat dung mon tu dong nhu cau.
        long order = db.queryForObject("""
                INSERT INTO orders(listing_id, buyer_id, seller_id, price_vnd, status,
                                   expires_at, reserved_until)
                VALUES (?,?,?,50000,'COMPLETED',now() + interval '1 day',now() + interval '1 day')
                RETURNING id
                """, Long.class, cheap, w1, seller);
        wants.onOrderCompleted(order);
        String wantStatus = db.queryForObject(
                "SELECT status FROM book_wants WHERE id = ?", String.class, wantId);
        assertEquals("FULFILLED", wantStatus);
        assertTrue(cheap > 0);
    }

    @Test
    void proposalReverseApprovalHoldsOnlyAfterWanterAccepts() throws Exception {
        long seller = account("ProposalSeller");
        long wanter = account("ProposalWanter");
        long other = account("ProposalOther");
        long listing = listing(seller, 60000, "SELL");
        createWant(wanter, """
                {"universityCode":"HCMUE","courseCode":"COMP1015","wantedType":"SELL",
                 "maxPriceVnd":100000}
                """);
        long wantId = db.queryForObject(
                "SELECT id FROM book_wants WHERE user_id = ?", Long.class, wanter);

        // Nguoi khac khong de xuat bang tin khong phai cua minh.
        mvc.perform(post("/api/v1/me/wants/" + wantId + "/proposals")
                        .header("Authorization", token(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":" + listing + "}"))
                .andExpect(status().isForbidden());

        String body = mvc.perform(post("/api/v1/me/wants/" + wantId + "/proposals")
                        .header("Authorization", token(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":" + listing + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.proposal").value(true))
                .andReturn().getResponse().getContentAsString();
        long orderId = db.queryForObject(
                "SELECT id FROM orders WHERE want_id = ? AND proposal", Long.class, wantId);
        assertTrue(body.contains(String.valueOf(orderId)));
        // Chua duyet: sach chua bi giu.
        String listingStatus = db.queryForObject(
                "SELECT status FROM listings WHERE id = ?", String.class, listing);
        assertEquals("AVAILABLE", listingStatus);
        // De xuat trung bi chan.
        mvc.perform(post("/api/v1/me/wants/" + wantId + "/proposals")
                        .header("Authorization", token(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":" + listing + "}"))
                .andExpect(status().isConflict());
        // Chu tin khong tu duyet de xuat cua minh duoc.
        mvc.perform(post("/api/v1/orders/" + orderId + "/accept")
                        .header("Authorization", token(seller))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        // Nguoi tim sach duyet: sach bi giu, don sang cho ban giao (tien mat).
        mvc.perform(post("/api/v1/orders/" + orderId + "/accept")
                        .header("Authorization", token(wanter))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AWAITING_HANDOVER"))
                .andExpect(jsonPath("$.data.proposal").value(true));
        listingStatus = db.queryForObject(
                "SELECT status FROM listings WHERE id = ?", String.class, listing);
        assertEquals("IN_TRANSACTION", listingStatus);

        // De xuat thu hai: nguoi de xuat rut duoc truoc duyet, sach van trong.
        long listing2 = listing(seller, 70000, "SELL");
        long wanter2 = account("ProposalWanter2");
        createWant(wanter2, """
                {"universityCode":"HCMUE","courseCode":"COMP1015","wantedType":"ANY"}
                """);
        long want2 = db.queryForObject(
                "SELECT id FROM book_wants WHERE user_id = ?", Long.class, wanter2);
        mvc.perform(post("/api/v1/me/wants/" + want2 + "/proposals")
                        .header("Authorization", token(seller))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":" + listing2 + "}"))
                .andExpect(status().isCreated());
        long order2 = db.queryForObject(
                "SELECT id FROM orders WHERE want_id = ? AND proposal", Long.class, want2);
        mvc.perform(post("/api/v1/orders/" + order2 + "/withdraw")
                        .header("Authorization", token(seller)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        String listing2Status = db.queryForObject(
                "SELECT status FROM listings WHERE id = ?", String.class, listing2);
        assertEquals("AVAILABLE", listing2Status);
    }

    @Test
    void wantWithSpecificBookAnyBookAndFreeTitle() throws Exception {
        long seller = account("BookWantSeller");
        long exact = account("BookWantExact");
        long any = account("BookWantAny");
        long free = account("BookWantFree");
        long bookId = db.queryForObject("""
                INSERT INTO books(title, author) VALUES ('Sach chuan mon', 'Tac gia')
                RETURNING id
                """, Long.class);
        db.update("INSERT INTO course_books(course_id, book_id) VALUES (?, ?)",
                courseId(), bookId);

        // Nhu cau dung sach chuan.
        mvc.perform(post("/api/v1/me/wants").header("Authorization", token(exact))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"universityCode\":\"HCMUE\",\"courseCode\":\"COMP1015\","
                                + "\"wantedType\":\"ANY\",\"bookId\":" + bookId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.bookId").value(bookId))
                .andExpect(jsonPath("$.data.bookTitle").value("Sach chuan mon"));
        // Sach bat ky cua mon.
        createWant(any, """
                {"universityCode":"HCMUE","courseCode":"COMP1015","wantedType":"ANY"}
                """);
        // Sach ngoai danh muc ghi ten.
        mvc.perform(post("/api/v1/me/wants").header("Authorization", token(free))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"universityCode":"HCMUE","courseCode":"COMP1015",
                                 "wantedType":"ANY","bookTitle":"Sach ngoai danh muc"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.bookTitle").value("Sach ngoai danh muc"));
        // Sach chuan khong thuoc mon bi chan.
        long otherBook = db.queryForObject("""
                INSERT INTO books(title) VALUES ('Sach mon khac') RETURNING id
                """, Long.class);
        long another = account("BookWantAnother");
        mvc.perform(post("/api/v1/me/wants").header("Authorization", token(another))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"universityCode\":\"HCMUE\",\"courseCode\":\"COMP1015\","
                                + "\"wantedType\":\"ANY\",\"bookId\":" + otherBook + "}"))
                .andExpect(status().isBadRequest());

        // Tin dung sach: thong bao ghi dung sach; tin khac sach cung mon ghi khac sach chuan.
        long exactListing = listing(seller, 50000, "SELL");
        db.update("UPDATE listings SET book_id = ? WHERE id = ?", bookId, exactListing);
        wants.onListingAvailable(exactListing);
        String msg = db.queryForObject("""
                SELECT message FROM notifications
                WHERE recipient_id = ? AND type = 'WANT_MATCH' ORDER BY id DESC LIMIT 1
                """, String.class, exact);
        assertTrue(msg.contains("đúng sách"), msg);
        long otherListing = listing(seller, 50000, "SELL");
        wants.onListingAvailable(otherListing);
        msg = db.queryForObject("""
                SELECT message FROM notifications
                WHERE recipient_id = ? AND type = 'WANT_MATCH' ORDER BY id DESC LIMIT 1
                """, String.class, exact);
        assertTrue(msg.contains("khác sách chuẩn"), msg);
    }
}
