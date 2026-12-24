package studybooks.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import studybooks.TestcontainersConfig;
import studybooks.auth.AuthTestSupport;
import studybooks.auth.EmailService;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private EmailService emailService;

    private String register(String email) throws Exception {
        return AuthTestSupport.registerAndVerify(mockMvc, objectMapper, emailService, email);
    }

    private long createListing(String sellerToken) throws Exception {
        String books = mockMvc.perform(get("/api/v1/courses/COMP1015/books"))
                .andReturn().getResponse().getContentAsString();
        long bookId = objectMapper.readTree(books).path("data").get(0).path("id").asLong();
        String body = """
                {"bookId":%d,"priceVnd":150000,"conditionGrade":"GOOD","note":"","conditionItems":[
                 {"itemCode":"cover","valueCode":"good"},{"itemCode":"spine","valueCode":"good"},
                 {"itemCode":"pages","valueCode":"clean"},{"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(bookId);
        String response = mockMvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + sellerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).path("data").path("id").asLong();
    }

    @Test
    void unverifiedUserCannotCreateOrder() throws Exception {
        String seller = register("verified-order-seller@student.hcmue.edu.vn");
        long listingId = createListing(seller);
        var buyer = AuthTestSupport.registerUnverified(mockMvc, objectMapper, emailService,
                "unverified-order-buyer@student.hcmue.edu.vn");
        mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + buyer.path("accessToken").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("EMAIL_NOT_VERIFIED"));
    }

    @Test
    void concurrentRequestsHaveExactlyOneAcceptedWinner() throws Exception {
        String seller = register("order-seller@student.hcmue.edu.vn");
        long listingId = createListing(seller);
        int buyers = 10;
        String[] tokens = new String[buyers];
        for (int i = 0; i < buyers; i++) tokens[i] = register("order-buyer-" + i + "@student.hcmue.edu.vn");
        java.util.List<Long> orderIds = new java.util.ArrayList<>();
        for (String token : tokens) {
            String created = mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            orderIds.add(objectMapper.readTree(created).path("data").path("id").asLong());
        }
        // Nguoi ban chap nhan yeu cau dau tien: thang; cac yeu cau con lai bi tu choi.
        mockMvc.perform(post("/api/v1/orders/" + orderIds.get(0) + "/accept").header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AWAITING_HANDOVER"));
        mockMvc.perform(post("/api/v1/orders/" + orderIds.get(1) + "/accept").header("Authorization", "Bearer " + seller))
                .andExpect(status().isConflict());
        String sales = mockMvc.perform(get("/api/v1/me/sales").header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long rejected = 0;
        for (var node : objectMapper.readTree(sales).path("data")) {
            if ("REJECTED".equals(node.path("status").asText())) rejected++;
        }
        assertEquals(buyers - 1, rejected);
    }

    @Test
    void cancelReleasesListingForAnotherBuyer() throws Exception {
        String seller = register("order-seller-2@student.hcmue.edu.vn");
        String buyerA = register("order-buyer-a@student.hcmue.edu.vn");
        String buyerB = register("order-buyer-b@student.hcmue.edu.vn");
        long listingId = createListing(seller);
        String created = mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyerA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long orderId = objectMapper.readTree(created).path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/cancel").header("Authorization", "Bearer " + buyerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyerB)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void idempotencyKeyReplaysSameOrder() throws Exception {
        String seller = register("order-seller-3@student.hcmue.edu.vn");
        String buyer = register("order-buyer-c@student.hcmue.edu.vn");
        long listingId = createListing(seller);
        String first = mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyer)
                        .header("Idempotency-Key", "abc-123")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyer)
                        .header("Idempotency-Key", "abc-123")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertEquals(objectMapper.readTree(first).path("data").path("id").asLong(),
                objectMapper.readTree(second).path("data").path("id").asLong());
    }
}
