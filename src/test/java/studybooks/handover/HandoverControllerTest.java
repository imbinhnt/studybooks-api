package studybooks.handover;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class HandoverControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String register(String email) throws Exception {
        String body = """
                {"email":"%s","password":"matkhau123","displayName":"Người Dùng"}
                """.formatted(email);
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).path("data").path("accessToken").asText();
    }

    private long requestedOrder(String seller, String buyer) throws Exception {
        String books = mockMvc.perform(get("/api/v1/courses/COMP1015/books"))
                .andReturn().getResponse().getContentAsString();
        long bookId = objectMapper.readTree(books).path("data").get(0).path("id").asLong();
        String listingBody = """
                {"bookId":%d,"priceVnd":150000,"conditionGrade":"GOOD","note":"","conditionItems":[
                 {"itemCode":"cover","valueCode":"good"},{"itemCode":"spine","valueCode":"good"},
                 {"itemCode":"pages","valueCode":"clean"},{"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(bookId);
        String listing = mockMvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + seller)
                        .contentType(MediaType.APPLICATION_JSON).content(listingBody))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long listingId = objectMapper.readTree(listing).path("data").path("id").asLong();
        String order = mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(order).path("data").path("id").asLong();
    }

    private long confirmedOrder(String seller, String buyer) throws Exception {
        long orderId = requestedOrder(seller, buyer);
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm").header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/payment").header("Authorization", "Bearer " + buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"CASH\"}"))
                .andExpect(status().isOk());
        return orderId;
    }

    private void confirmHandover(String token, long orderId) throws Exception {
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void bothOneTapConfirmationsCompleteOrderAndSellListing() throws Exception {
        String seller = register("hand-seller@student.hcmue.edu.vn");
        String buyer = register("hand-buyer@student.hcmue.edu.vn");
        long orderId = confirmedOrder(seller, buyer);
        // Mot ben xac nhan chua du: don van o AWAITING_HANDOVER (FR-HAND-06).
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sellerConfirmed").value(true))
                .andExpect(jsonPath("$.data.requesterConfirmed").value(false))
                .andExpect(jsonPath("$.data.orderStatus").value("AWAITING_HANDOVER"));
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("COMPLETED"));
        mockMvc.perform(get("/api/v1/search").param("course", "COMP1015"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        // Xac nhan lai sau khi hoan tat bi tu choi.
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isConflict());
    }

    @Test
    void buyerFirstAndDoubleClickStillNeedsSellerConfirmation() throws Exception {
        String seller = register("hand-seller-2@student.hcmue.edu.vn");
        String buyer = register("hand-buyer-2@student.hcmue.edu.vn");
        long orderId = confirmedOrder(seller, buyer);
        // Nguoi mua bam truoc: don chua hoan tat, co xac nhan phia mua hien o /me/orders.
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requesterConfirmed").value(true))
                .andExpect(jsonPath("$.data.sellerConfirmed").value(false))
                .andExpect(jsonPath("$.data.orderStatus").value("AWAITING_HANDOVER"));
        mockMvc.perform(get("/api/v1/me/orders").header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].buyerHandoverConfirmed").value(true))
                .andExpect(jsonPath("$.data[0].sellerHandoverConfirmed").value(false))
                .andExpect(jsonPath("$.data[0].status").value("AWAITING_HANDOVER"));
        // Mot phia bam hai lan khong tu hoan tat don.
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("AWAITING_HANDOVER"));
        // Phia con lai xac nhan moi hoan tat.
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("COMPLETED"));
    }

    @Test
    void outsiderCannotConfirmHandover() throws Exception {
        String seller = register("hand-seller-3@student.hcmue.edu.vn");
        String buyer = register("hand-buyer-3@student.hcmue.edu.vn");
        String outsider = register("hand-outsider@student.hcmue.edu.vn");
        long orderId = confirmedOrder(seller, buyer);
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + outsider))
                .andExpect(status().isForbidden());
    }

    @Test
    void cancelBlockedAfterOneSideConfirmsHandover() throws Exception {
        String seller = register("hand-seller-4@student.hcmue.edu.vn");
        String buyer = register("hand-buyer-4@student.hcmue.edu.vn");
        // Chua phia nao xac nhan ban giao thi huy binh thuong.
        long cancellable = confirmedOrder(seller, buyer);
        String cancelled = mockMvc.perform(post("/api/v1/orders/" + cancellable + "/cancel")
                        .header("Authorization", "Bearer " + buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Doi y\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andReturn().getResponse().getContentAsString();
        // Rut tin vua mo lai de khong lam ban ket qua tim kiem cua test khac.
        long reopenedListing = objectMapper.readTree(cancelled).path("data").path("listingId").asLong();
        mockMvc.perform(post("/api/v1/me/listings/" + reopenedListing + "/withdraw")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk());
        // Mot phia da xac nhan thi ca hai phia deu khong huy don phuong duoc.
        long orderId = confirmedOrder(seller, buyer);
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + buyer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Huy sau xac nhan\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CANCEL_BLOCKED_AFTER_HANDOVER_CONFIRMATION"));
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/cancel")
                        .header("Authorization", "Bearer " + seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Huy sau xac nhan\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CANCEL_BLOCKED_AFTER_HANDOVER_CONFIRMATION"));
        // Phia con lai xac nhan thi don van hoan tat du hai xac nhan.
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("COMPLETED"));
    }

    @Test
    void withdrawBlockedAfterHandoverConfirmationAndValidWithdrawReleasesListing() throws Exception {
        String seller = register("hand-seller-5@student.hcmue.edu.vn");
        String buyer = register("hand-buyer-5@student.hcmue.edu.vn");
        // Chieu 1: nguoi mua da xac nhan nhan sach, rut yeu cau bi chan.
        long buyerConfirmed = confirmedOrder(seller, buyer);
        confirmHandover(buyer, buyerConfirmed);
        mockMvc.perform(post("/api/v1/orders/" + buyerConfirmed + "/withdraw")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CANCEL_BLOCKED_AFTER_HANDOVER_CONFIRMATION"));
        confirmHandover(seller, buyerConfirmed);
        // Chieu 2: nguoi ban da xac nhan giao sach, rut yeu cau van bi chan.
        long sellerConfirmed = confirmedOrder(seller, buyer);
        confirmHandover(seller, sellerConfirmed);
        mockMvc.perform(post("/api/v1/orders/" + sellerConfirmed + "/withdraw")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("CANCEL_BLOCKED_AFTER_HANDOVER_CONFIRMATION"));
        confirmHandover(buyer, sellerConfirmed);
        // Rut yeu cau hop le khi chua duyet: don huy, tin van trong.
        long requested = requestedOrder(seller, buyer);
        String withdrawn = mockMvc.perform(post("/api/v1/orders/" + requested + "/withdraw")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andReturn().getResponse().getContentAsString();
        long listingId = objectMapper.readTree(withdrawn).path("data").path("listingId").asLong();
        String mine = mockMvc.perform(get("/api/v1/me/listings")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        boolean available = false;
        for (var node : objectMapper.readTree(mine).path("data")) {
            if (node.path("id").asLong() == listingId) {
                available = "AVAILABLE".equals(node.path("status").asText());
            }
        }
        org.assertj.core.api.Assertions.assertThat(available).isTrue();
        // Don tin vua giai phong de khong lam ban tim kiem cua test khac.
        mockMvc.perform(post("/api/v1/me/listings/" + listingId + "/withdraw")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk());
    }
}
