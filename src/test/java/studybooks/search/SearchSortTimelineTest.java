package studybooks.search;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class SearchSortTimelineTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private String register(String email, String name) throws Exception {
        String response = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"matkhau123\",\"displayName\":\"%s\"}"
                                .formatted(email, name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("accessToken").asText();
    }

    private long create(String token, String type, String title, long price) throws Exception {
        String body = """
                {"type":"%s","title":"%s","author":"Nhóm kiểm thử 13","courseCodes":["COMP1018"],
                 "priceVnd":%d,"conditionGrade":"GOOD","note":"Tin kiểm thử sắp xếp 13",
                 "conditionItems":[{"itemCode":"cover","valueCode":"good"},
                   {"itemCode":"spine","valueCode":"firm"},{"itemCode":"pages","valueCode":"clean"},
                   {"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(type, title, price);
        String response = mvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("id").asLong();
    }

    private List<String> searchTitles(String query) throws Exception {
        String response = mvc.perform(get("/api/v1/search?" + query))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> titles = new ArrayList<>();
        for (JsonNode item : json.readTree(response).path("data")) titles.add(item.path("title").asText());
        return titles;
    }

    @Test
    void typeFilterAndPriceSortWithGiftExchangeLast() throws Exception {
        String seller = register("sort01@student.hcmue.edu.vn", "Người Bán Sắp Xếp");
        create(seller, "SELL", "Sort13Book Re", 50000);
        create(seller, "SELL", "Sort13Book Dat", 150000);
        create(seller, "EXCHANGE", "Sort13Book Doi", 0);
        create(seller, "GIFT", "Sort13Book Tang", 0);

        org.assertj.core.api.Assertions.assertThat(searchTitles("q=Sort13Book&type=SELL"))
                .containsExactlyInAnyOrder("Sort13Book Re", "Sort13Book Dat");
        org.assertj.core.api.Assertions.assertThat(searchTitles("q=Sort13Book&type=EXCHANGE"))
                .containsExactly("Sort13Book Doi");
        org.assertj.core.api.Assertions.assertThat(searchTitles("q=Sort13Book&type=GIFT"))
                .containsExactly("Sort13Book Tang");
        // Kết hợp loại tin + trường + môn + tình trạng.
        org.assertj.core.api.Assertions.assertThat(
                searchTitles("q=Sort13Book&type=SELL&university=hcmue&course=COMP1018&grade=GOOD"))
                .hasSize(2);
        org.assertj.core.api.Assertions.assertThat(
                searchTitles("q=Sort13Book&type=SELL&university=khongco")).isEmpty();

        List<String> asc = searchTitles("q=Sort13Book&sort=price_asc");
        org.assertj.core.api.Assertions.assertThat(asc.subList(0, 2))
                .containsExactly("Sort13Book Re", "Sort13Book Dat");
        org.assertj.core.api.Assertions.assertThat(asc.subList(2, 4))
                .containsExactlyInAnyOrder("Sort13Book Doi", "Sort13Book Tang");
        List<String> desc = searchTitles("q=Sort13Book&sort=price_desc");
        org.assertj.core.api.Assertions.assertThat(desc.subList(0, 2))
                .containsExactly("Sort13Book Dat", "Sort13Book Re");
        org.assertj.core.api.Assertions.assertThat(desc.subList(2, 4))
                .containsExactlyInAnyOrder("Sort13Book Doi", "Sort13Book Tang");
        // Mới nhất: tin tạo sau cùng đứng đầu.
        org.assertj.core.api.Assertions.assertThat(searchTitles("q=Sort13Book&sort=newest").get(0))
                .isEqualTo("Sort13Book Tang");

        mvc.perform(get("/api/v1/search?q=Sort13Book&type=KHONGCO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_LISTING_TYPE"));
        // Tham số sắp xếp độc hại không gây lỗi máy chủ, rơi về mặc định.
        mvc.perform(get("/api/v1/search?q=Sort13Book&sort=price_vnd;DROP+TABLE+listings"))
                .andExpect(status().isOk());
    }

    @Test
    void timelineOnlyForParticipantsInOrder() throws Exception {
        String seller = register("sort02@student.hcmue.edu.vn", "Chủ Tin Timeline");
        String buyer = register("sort03@student.hcmue.edu.vn", "Người Mua Timeline");
        String outsider = register("sort04@student.hcmue.edu.vn", "Người Ngoài Timeline");
        long listingId = create(seller, "SELL", "Timeline13Book", 80000);

        String response = mvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyer)
                        .header("Idempotency-Key", "timeline-test-" + listingId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":%d,\"paymentMethod\":\"CASH\"}".formatted(listingId)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long orderId = json.readTree(response).path("data").path("id").asLong();

        mvc.perform(post("/api/v1/orders/" + orderId + "/accept")
                        .header("Authorization", "Bearer " + seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk());

        String timeline = mvc.perform(get("/api/v1/orders/" + orderId + "/timeline")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> statuses = new ArrayList<>();
        for (JsonNode entry : json.readTree(timeline).path("data")) {
            statuses.add(entry.path("status").asText());
            org.assertj.core.api.Assertions.assertThat(entry.path("label").asText()).isNotBlank();
            org.assertj.core.api.Assertions.assertThat(entry.path("at").asText()).isNotBlank();
        }
        org.assertj.core.api.Assertions.assertThat(statuses.get(0)).isEqualTo("REQUESTED");
        org.assertj.core.api.Assertions.assertThat(statuses).contains("ACCEPTED", "AWAITING_HANDOVER");
        // Hai su kien xac nhan ban giao tung phia phai hien, dung thu tu thoi gian.
        int buyerConfirmed = statuses.indexOf("BUYER_HANDOVER_CONFIRMED");
        int sellerConfirmed = statuses.indexOf("SELLER_HANDOVER_CONFIRMED");
        org.assertj.core.api.Assertions.assertThat(buyerConfirmed).isGreaterThan(0);
        org.assertj.core.api.Assertions.assertThat(sellerConfirmed).isGreaterThan(buyerConfirmed);
        List<String> labels = new ArrayList<>();
        for (JsonNode entry : json.readTree(timeline).path("data")) {
            labels.add(entry.path("label").asText());
        }
        org.assertj.core.api.Assertions.assertThat(labels)
                .contains("Người mua đã xác nhận nhận sách", "Người bán đã xác nhận giao sách");
        org.assertj.core.api.Assertions.assertThat(statuses.get(statuses.size() - 1))
                .isEqualTo("COMPLETED");

        mvc.perform(get("/api/v1/orders/" + orderId + "/timeline")
                        .header("Authorization", "Bearer " + outsider))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/orders/" + orderId + "/timeline"))
                .andExpect(status().isUnauthorized());
    }
}
