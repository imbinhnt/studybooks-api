package studybooks.rating;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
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
class RatingControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired ObjectMapper json;

    private String seller;
    private String buyer;
    private String other;
    private long sale;
    private long sale2;

    @BeforeEach
    void setup() {
        long sellerId = db.queryForObject(
                "SELECT id FROM users WHERE email = 'school-search@student.hcmue.edu.vn'", Long.class);
        seller = bearer(sellerId);
        buyer = bearer(account("Buyer"));
        other = bearer(account("Other"));
        sale = listing("S1");
        sale2 = listing("S2");
    }

    private long account(String name) {
        return db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role)
                VALUES (?, 'test', ?, 'USER') RETURNING id
                """, Long.class, name + "@hcmue.edu.vn", name);
    }

    private String bearer(long id) {
        return "Bearer " + jwt.createAccessToken(users.findById(id).orElseThrow());
    }

    private long listing(String title) {
        return db.queryForObject(
                "SELECT id FROM listings WHERE author = 'Nhóm kiểm thử 02' AND title = ?", Long.class, title);
    }

    private long request(String token, long listingId) throws Exception {
        String body = mvc.perform(post("/api/v1/orders").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":%d,\"paymentMethod\":\"CASH\"}".formatted(listingId)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("data").path("id").asLong();
    }

    private long completedOrder(String token, long listingId) throws Exception {
        long orderId = request(token, listingId);
        mvc.perform(post("/api/v1/orders/{id}/accept", orderId).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/{id}/confirm-handover", orderId).header("Authorization", token))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/{id}/confirm-handover", orderId).header("Authorization", seller))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.orderStatus").value("COMPLETED"));
        return orderId;
    }

    private ResultActions rate(String token, long orderId, String body) throws Exception {
        return mvc.perform(post("/api/v1/orders/{id}/rating", orderId).header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void bothPartiesRateOnceAndSecondTimeIsRejected() throws Exception {
        long orderId = completedOrder(buyer, sale);
        rate(buyer, orderId, "{\"stars\":5,\"comment\":\"Sách đúng mô tả\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stars").value(5))
                .andExpect(jsonPath("$.data.comment").value("Sách đúng mô tả"));
        rate(seller, orderId, "{\"stars\":4}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.stars").value(4));
        rate(buyer, orderId, "{\"stars\":1}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("ALREADY_RATED"));
        mvc.perform(get("/api/v1/me/ratings").header("Authorization", buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].orderId").value(orderId))
                .andExpect(jsonPath("$.data[0].stars").value(5));
    }

    @Test
    void unfinishedOrderAndOutsiderAreRejected() throws Exception {
        long orderId = request(buyer, sale);
        rate(buyer, orderId, "{\"stars\":5}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("ORDER_NOT_COMPLETED"));
        long completed = completedOrder(buyer, sale2);
        rate(other, completed, "{\"stars\":5}")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("NOT_ORDER_PARTICIPANT"));
        mvc.perform(post("/api/v1/orders/{id}/rating", completed)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stars\":5}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void starsOutsideOneToFiveAreRejected() throws Exception {
        long orderId = completedOrder(buyer, sale);
        for (String body : new String[] {"{\"stars\":0}", "{\"stars\":6}", "{}", "{\"stars\":null}"}) {
            rate(buyer, orderId, body)
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_STARS"));
        }
    }

    @Test
    void searchShowsAverageAndCountAndNullWhenUnrated() throws Exception {
        var search = get("/api/v1/search").param("q", "kiem thu 02");
        mvc.perform(search).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.title == 'S3')].sellerRatingCount", hasItem(0)))
                .andExpect(content().string(containsString("\"sellerRatingAverage\":null")));
        rate(buyer, completedOrder(buyer, sale), "{\"stars\":5}").andExpect(status().isCreated());
        rate(other, completedOrder(other, sale2), "{\"stars\":3}").andExpect(status().isCreated());
        mvc.perform(search).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.title == 'S3')].sellerRatingCount", hasItem(2)))
                .andExpect(jsonPath("$.data[?(@.title == 'S3')].sellerRatingAverage", hasItem(4.0)));
    }
}
