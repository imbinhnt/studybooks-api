package studybooks.payment;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class PaymentSimulatorTest {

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

    /** Đơn chuyển khoản đã duyệt, đang chờ thanh toán. */
    private long awaitingPaymentOrder(String seller, String buyer, String title, long price)
            throws Exception {
        String body = """
                {"type":"SELL","title":"%s","author":"Nhóm kiểm thử 14","courseCodes":["COMP1018"],
                 "priceVnd":%d,"conditionGrade":"GOOD","note":"Tin kiểm thử thanh toán 14",
                 "acceptCash":true,"acceptTransfer":true,
                 "conditionItems":[{"itemCode":"cover","valueCode":"good"},
                   {"itemCode":"spine","valueCode":"firm"},{"itemCode":"pages","valueCode":"clean"},
                   {"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(title, price);
        String listing = mvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + seller)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long listingId = json.readTree(listing).path("data").path("id").asLong();
        String order = mvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyer)
                        .header("Idempotency-Key", "sim-test-" + listingId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":%d,\"paymentMethod\":\"BANK_TRANSFER\"}".formatted(listingId)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long orderId = json.readTree(order).path("data").path("id").asLong();
        mvc.perform(post("/api/v1/orders/" + orderId + "/accept")
                        .header("Authorization", "Bearer " + seller)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AWAITING_PAYMENT"));
        return orderId;
    }

    private String createSession(String buyer, long orderId) throws Exception {
        String response = mvc.perform(post("/api/v1/orders/" + orderId + "/payment-session")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("txnCode").asText();
    }

    private ResultActions callback(String token, String txn, String result, long amount)
            throws Exception {
        return mvc.perform(post("/api/v1/payments/simulator/callback")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"txnCode\":\"%s\",\"result\":\"%s\",\"amountVnd\":%d}"
                        .formatted(txn, result, amount)));
    }

    private String orderStatus(long orderId) {
        return jdbc.sql("SELECT status FROM orders WHERE id = ?")
                .param(orderId).query(String.class).single();
    }

    @Test
    void successMovesToBuyerReportedPaidAndDuplicateIsIdempotent() throws Exception {
        String seller = register("sim01@student.hcmue.edu.vn", "Chủ Tin Sim");
        String buyer = register("sim02@student.hcmue.edu.vn", "Người Mua Sim");
        long orderId = awaitingPaymentOrder(seller, buyer, "Sim14Book Thanh Cong", 120000);

        String txn = createSession(buyer, orderId);
        // Tạo lại phiên khi đang chờ trả cùng mã, không tạo giao dịch trùng.
        assertThat(createSession(buyer, orderId)).isEqualTo(txn);

        callback(buyer, txn, "SUCCEEDED", 120000)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("BUYER_REPORTED_PAID"))
                .andExpect(jsonPath("$.data.duplicate").value(false));
        // Vẫn chờ chủ tin xác nhận, chưa nhảy sang bàn giao.
        assertThat(orderStatus(orderId)).isEqualTo("BUYER_REPORTED_PAID");

        callback(buyer, txn, "SUCCEEDED", 120000)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.result").value("SUCCEEDED"));
        Integer sessions = jdbc.sql("SELECT COUNT(*) FROM payment_sessions WHERE order_id = ?")
                .param(orderId).query(Integer.class).single();
        assertThat(sessions).isEqualTo(1);

        mvc.perform(post("/api/v1/orders/" + orderId + "/confirm-received")
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk());
        assertThat(orderStatus(orderId)).isEqualTo("AWAITING_HANDOVER");
    }

    @Test
    void failureAndTimeoutStayAwaitingPaymentAndRetryWorks() throws Exception {
        String seller = register("sim03@student.hcmue.edu.vn", "Chủ Tin Sim Hai");
        String buyer = register("sim04@student.hcmue.edu.vn", "Người Mua Sim Hai");
        long orderId = awaitingPaymentOrder(seller, buyer, "Sim14Book That Bai", 90000);

        String first = createSession(buyer, orderId);
        callback(buyer, first, "FAILED", 90000).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("AWAITING_PAYMENT"));
        assertThat(orderStatus(orderId)).isEqualTo("AWAITING_PAYMENT");

        String second = createSession(buyer, orderId);
        assertThat(second).isNotEqualTo(first);
        callback(buyer, second, "TIMED_OUT", 90000).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("TIMED_OUT"));
        assertThat(orderStatus(orderId)).isEqualTo("AWAITING_PAYMENT");

        String third = createSession(buyer, orderId);
        callback(buyer, third, "SUCCEEDED", 90000).andExpect(status().isOk());
        assertThat(orderStatus(orderId)).isEqualTo("BUYER_REPORTED_PAID");
    }

    @Test
    void amountMismatchAndOutsiderAreRejected() throws Exception {
        String seller = register("sim05@student.hcmue.edu.vn", "Chủ Tin Sim Ba");
        String buyer = register("sim06@student.hcmue.edu.vn", "Người Mua Sim Ba");
        String outsider = register("sim07@student.hcmue.edu.vn", "Người Ngoài Sim");
        long orderId = awaitingPaymentOrder(seller, buyer, "Sim14Book Sai Tien", 70000);
        String txn = createSession(buyer, orderId);

        callback(buyer, txn, "SUCCEEDED", 1000)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("AMOUNT_MISMATCH"));
        assertThat(orderStatus(orderId)).isEqualTo("AWAITING_PAYMENT");

        mvc.perform(post("/api/v1/orders/" + orderId + "/payment-session")
                        .header("Authorization", "Bearer " + outsider))
                .andExpect(status().isForbidden());
        callback(outsider, txn, "SUCCEEDED", 70000).andExpect(status().isForbidden());
        assertThat(orderStatus(orderId)).isEqualTo("AWAITING_PAYMENT");
    }
}
