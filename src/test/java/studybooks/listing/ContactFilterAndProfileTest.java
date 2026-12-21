package studybooks.listing;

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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class ContactFilterAndProfileTest {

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

    private long bookId() throws Exception {
        String response = mvc.perform(get("/api/v1/courses/COMP1015/books"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").get(0).path("id").asLong();
    }

    private ResultActions createListing(String token, String note) throws Exception {
        String body = """
                {"bookId":%d,"priceVnd":100000,"conditionGrade":"GOOD","note":%s,
                 "conditionItems":[{"itemCode":"cover","valueCode":"good"},
                   {"itemCode":"spine","valueCode":"good"},{"itemCode":"pages","valueCode":"clean"},
                   {"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(bookId(), json.writeValueAsString(note));
        return mvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void descriptionWithContactIsRejected() throws Exception {
        String token = register("loc01@student.hcmue.edu.vn", "Người Bán Lọc");
        for (String note : new String[] {
                "Liên hệ 0901234567 để xem sách",
                "Số của mình 0901.234.567 nhé",
                "Gọi 0901 234 567",
                "không chín không một hai ba bốn năm sáu bảy, số không901234567",
                "Nhắn zalo.me/nguoiban hoặc facebook.com/nguoiban",
                "Email minh.nguyen@gmail.com",
                "Xem thêm tại instagram.com/sachcu và t.me/sachcu",
                // QA16-05: các cách viết lách từng qua mặt bộ lọc.
                "không chín không một hai ba bốn năm sáu bảy",
                "khong 9 khong 1 2 3 4 5 6 7",
                "(+84) 901 234 567",
                "qa16 @ gmail . com",
                "liên hệ qua fb nhé nguoiban",
                "nhắn zalo cho mình để xem sách"}) {
            createListing(token, note)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("CONTACT_IN_DESCRIPTION"));
        }
    }

    @Test
    void legitimateDescriptionIsAccepted() throws Exception {
        String token = register("loc02@student.hcmue.edu.vn", "Người Bán Hợp Lệ");
        createListing(token, "Giáo trình COMP1084 bản in năm 2024, 320 trang, giá bìa 180.000đ, "
                        + "học phần COMP1015 chương 3 đến 5, còn mới 90%")
                .andExpect(status().isCreated());
        createListing(token, "Sách Toán 12 tập 1, xuất bản 2019, ISBN 978-604-0-12345-6")
                .andExpect(status().isCreated());
        createListing(token, "Bản in năm hai không hai bốn, học kỳ 7, còn mới chín mươi phần trăm")
                .andExpect(status().isCreated());
    }

    @Test
    void listingPriceTitleAndNoteLimits() throws Exception {
        String token = register("loc03@student.hcmue.edu.vn", "Người Bán Giới Hạn");
        // QA16-09: giá phi lý, tiêu đề và mô tả quá dài bị từ chối rõ ràng.
        for (String[] bodyAndCode : new String[][] {
                {listingBody(999_999_999L, null, "Sách còn tốt"), "INVALID_PRICE"},
                {listingBody(5_000_001L, null, "Sách còn tốt"), "INVALID_PRICE"},
                {listingBody(100_000L, "x".repeat(201), "Sách còn tốt"), "TITLE_TOO_LONG"},
                {listingBody(100_000L, null, "a".repeat(2_001)), "NOTE_TOO_LONG"}}) {
            mvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content(bodyAndCode[0]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value(bodyAndCode[1]));
        }
        // Đúng trần vẫn đăng được.
        mvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(listingBody(5_000_000L, "x".repeat(200), "a".repeat(2_000))))
                .andExpect(status().isCreated());
    }

    private String listingBody(long priceVnd, String title, String note) throws Exception {
        return """
                {"bookId":%d,"priceVnd":%d,"title":%s,"conditionGrade":"GOOD","note":%s,
                 "conditionItems":[{"itemCode":"cover","valueCode":"good"},
                   {"itemCode":"spine","valueCode":"good"},{"itemCode":"pages","valueCode":"clean"},
                   {"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(bookId(), priceVnd,
                        title == null ? "null" : json.writeValueAsString(title),
                        json.writeValueAsString(note));
    }

    @Test
    void updateDisplayNameOnlyOwnAndValidates() throws Exception {
        String tokenA = register("ten01@student.hcmue.edu.vn", "Tên Cũ A");
        String tokenB = register("ten02@student.hcmue.edu.vn", "Tên Cũ B");

        mvc.perform(put("/api/v1/me/profile").header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"  Tên Mới A  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Tên Mới A"));
        // Người khác không bị đổi theo, kể cả khi cố gửi kèm id của người khác.
        mvc.perform(put("/api/v1/me/profile").header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":1,\"displayName\":\"Tên Mới B\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + tokenA))
                .andExpect(jsonPath("$.data.displayName").value("Tên Mới A"));

        for (String body : new String[] {
                "{\"displayName\":\"\"}", "{\"displayName\":\"   \"}", "{\"displayName\":\"A\"}",
                "{\"displayName\":\"" + "x".repeat(121) + "\"}", "{}"}) {
            mvc.perform(put("/api/v1/me/profile").header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("INVALID_DISPLAY_NAME"));
        }
        mvc.perform(put("/api/v1/me/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Khách\"}"))
                .andExpect(status().isUnauthorized());
    }
}
