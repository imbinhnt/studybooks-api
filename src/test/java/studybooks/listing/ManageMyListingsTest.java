package studybooks.listing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class ManageMyListingsTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;

    private String register(String email, String name) throws Exception {
        String response = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"matkhau123\",\"displayName\":\"%s\"}"
                                .formatted(email, name)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("accessToken").asText();
    }

    private long createListing(String token, String title) throws Exception {
        String body = """
                {"type":"SELL","title":"%s","author":"Nhóm kiểm thử 12","courseCodes":["COMP1018"],
                 "priceVnd":100000,"conditionGrade":"GOOD","note":"Mô tả cũ",
                 "conditionItems":[{"itemCode":"cover","valueCode":"good"},
                   {"itemCode":"spine","valueCode":"firm"},{"itemCode":"pages","valueCode":"clean"},
                   {"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(title);
        String response = mvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("id").asLong();
    }

    private ResultActions update(String token, long id, long price, String note) throws Exception {
        String body = """
                {"priceVnd":%d,"conditionGrade":"FAIR","acceptCash":true,"acceptTransfer":true,
                 "campusArea":"Cơ sở 2","note":%s,
                 "conditionItems":[{"itemCode":"cover","valueCode":"worn"},
                   {"itemCode":"spine","valueCode":"loose"},{"itemCode":"pages","valueCode":"yellowed"},
                   {"itemCode":"handwriting","valueCode":"few"}]}
                """.formatted(price, json.writeValueAsString(note));
        var request = put("/api/v1/me/listings/" + id)
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) request.header("Authorization", "Bearer " + token);
        return mvc.perform(request);
    }

    @Test
    void ownerCanUpdateWithdrawRenewAndAuditIsWritten() throws Exception {
        String owner = register("manage01@student.hcmue.edu.vn", "Chủ Tin 12");
        long id = createListing(owner, "QuanLy12Book");

        update(owner, id, 80000, "Mô tả mới, còn tốt")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priceVnd").value(80000))
                .andExpect(jsonPath("$.data.note").value("Mô tả mới, còn tốt"))
                .andExpect(jsonPath("$.data.conditionGrade").value("FAIR"));
        mvc.perform(get("/api/v1/listings/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priceVnd").value(80000));

        // Gia hạn không cộng dồn (QA16-08): bấm hai lần, hạn vẫn không vượt
        // quá hiện tại + 30 ngày.
        mvc.perform(post("/api/v1/me/listings/" + id + "/renew")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/me/listings/" + id + "/renew")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk());
        Double daysFromNow = jdbc.sql("SELECT EXTRACT(EPOCH FROM (expires_at - now())) / 86400 "
                        + "FROM listings WHERE id = ?")
                .param(id).query(Double.class).single();
        assertThat(daysFromNow).isBetween(29.0, 30.0);

        mvc.perform(post("/api/v1/me/listings/" + id + "/withdraw")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
        mvc.perform(get("/api/v1/listings/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/search?q=QuanLy12Book"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        Integer audits = jdbc.sql("SELECT COUNT(*) FROM audit_log WHERE entity_id = ? "
                        + "AND entity_type IN ('LISTING_UPDATED','LISTING_RENEWED','LISTING_WITHDRAWN')")
                .param(id).query(Integer.class).single();
        // Sửa 1 + gia hạn 2 lần + rút 1.
        assertThat(audits).isEqualTo(4);
    }

    @Test
    void otherUserAndGuestCannotManageListing() throws Exception {
        String owner = register("manage02@student.hcmue.edu.vn", "Chủ Tin Khác");
        String other = register("manage03@student.hcmue.edu.vn", "Người Ngoài");
        long id = createListing(owner, "Sách không phải của bạn");

        update(other, id, 1, "Phá giá").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("NOT_LISTING_OWNER"));
        mvc.perform(post("/api/v1/me/listings/" + id + "/withdraw")
                        .header("Authorization", "Bearer " + other))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/me/listings/" + id + "/renew")
                        .header("Authorization", "Bearer " + other))
                .andExpect(status().isForbidden());
        update(null, id, 1, "Khách sửa").andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/me/listings/" + id + "/withdraw"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void openOrderBlocksUpdateWithdrawRenewAndContactFilterApplies() throws Exception {
        String owner = register("manage04@student.hcmue.edu.vn", "Chủ Tin Có Đơn");
        String buyer = register("manage05@student.hcmue.edu.vn", "Người Mua 12");
        long id = createListing(owner, "Sách đang có yêu cầu");

        update(owner, id, 90000, "Gọi mình 0901234567")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("CONTACT_IN_DESCRIPTION"));

        mvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyer)
                        .header("Idempotency-Key", "manage-test-" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":%d,\"paymentMethod\":\"CASH\"}".formatted(id)))
                .andExpect(status().isCreated());

        update(owner, id, 90000, "Sửa khi có đơn").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("LISTING_HAS_OPEN_ORDER"));
        mvc.perform(post("/api/v1/me/listings/" + id + "/withdraw")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/me/listings/" + id + "/renew")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isConflict());
    }

    @Test
    void expiredListingRenewsBackIntoSearch() throws Exception {
        String owner = register("manage06@student.hcmue.edu.vn", "Chủ Tin Hết Hạn");
        long id = createListing(owner, "HetHan12Book");
        jdbc.sql("UPDATE listings SET expires_at = now() - interval '1 day' WHERE id = ?")
                .param(id).update();
        mvc.perform(get("/api/v1/search?q=HetHan12Book"))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(post("/api/v1/me/listings/" + id + "/renew")
                        .header("Authorization", "Bearer " + owner))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/search?q=HetHan12Book"))
                .andExpect(jsonPath("$.data.length()").value(1));
    }
}
