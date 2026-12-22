package studybooks.listing;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@Transactional
@Sql("/search-universities.sql")
class PublicListingTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    long sellerId;
    long listingId;
    long hiddenId;

    @BeforeEach
    void setUp() {
        sellerId = jdbc.sql("SELECT id FROM users WHERE email = 'school-search@student.hcmue.edu.vn'")
                .query(Long.class).single();
        jdbc.sql("UPDATE users SET contact_text = '0901234567' WHERE id = ?").param(sellerId).update();
        listingId = jdbc.sql("SELECT id FROM listings WHERE title = 'S1'").query(Long.class).single();
        jdbc.sql("UPDATE listings SET note = 'Sách còn mới', campus_area = 'Cơ sở 1' WHERE id = ?")
                .param(listingId).update();
        jdbc.sql("INSERT INTO listing_condition_items (listing_id, item_code, value_code) VALUES (?, 'cover', 'good')")
                .param(listingId).update();
        hiddenId = jdbc.sql("INSERT INTO listings (seller_id, title, type, condition_grade, price_vnd, status) "
                        + "VALUES (?, 'Tin ẩn', 'SELL', 'GOOD', 1000, 'HIDDEN_PENDING_REVIEW') RETURNING id")
                .param(sellerId).query(Long.class).single();
    }

    @Test
    void publicDetailReturnsFullListingWithoutContact() throws Exception {
        mvc.perform(get("/api/v1/listings/" + listingId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("S1"))
                .andExpect(jsonPath("$.data.note").value("Sách còn mới"))
                .andExpect(jsonPath("$.data.campusArea").value("Cơ sở 1"))
                .andExpect(jsonPath("$.data.courses[0].code").value("COMP1018"))
                .andExpect(jsonPath("$.data.courses[0].typicalSemester").value(3))
                .andExpect(jsonPath("$.data.conditionItems[0].itemCode").value("cover"))
                .andExpect(jsonPath("$.data.seller.id").value(sellerId))
                .andExpect(jsonPath("$.data.seller.ratingAverage").doesNotExist())
                .andExpect(jsonPath("$.data.seller.ratingCount").value(0))
                .andExpect(content().string(not(containsString("school-search@"))))
                .andExpect(content().string(not(containsString("0901234567"))));
    }

    @Test
    void hiddenOrMissingListingIsNotFoundForPublic() throws Exception {
        mvc.perform(get("/api/v1/listings/" + hiddenId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("LISTING_NOT_FOUND"))
                .andExpect(content().string(not(containsString("Tin ẩn"))));
        mvc.perform(get("/api/v1/listings/99999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("LISTING_NOT_FOUND"));
    }

    @Test
    void sellerProfileListsAvailableListingsWithoutEmailOrContact() throws Exception {
        mvc.perform(get("/api/v1/users/" + sellerId + "/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.seller.displayName").value("Người bán"))
                .andExpect(jsonPath("$.data.seller.universityCode").value("HCMUE"))
                .andExpect(jsonPath("$.data.seller.ratingAverage").doesNotExist())
                .andExpect(jsonPath("$.data.seller.ratingCount").value(0))
                .andExpect(jsonPath("$.data.listings.length()").value(4))
                .andExpect(jsonPath("$.data.trust.joinedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.trust.completedTransactions").value(0))
                .andExpect(jsonPath("$.data.trust.completionRate").doesNotExist())
                .andExpect(jsonPath("$.data.trust.ratingDistribution.5").value(0))
                .andExpect(jsonPath("$.data.trust.reviewsTotal").value(0))
                .andExpect(content().string(not(containsString("school-search@"))))
                .andExpect(content().string(not(containsString("0901234567"))))
                .andExpect(content().string(not(containsString("Tin ẩn"))));
        mvc.perform(get("/api/v1/users/99999999/profile"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/users/" + sellerId + "/reviews?page=0&size=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.total").value(0));
    }
}
