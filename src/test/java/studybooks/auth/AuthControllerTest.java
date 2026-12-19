package studybooks.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import studybooks.TestcontainersConfig;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String register(String email) throws Exception {
        String body = """
                {"email":"%s","password":"matkhau123","displayName":"Sinh Viên Thử"}
                """.formatted(email);
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return response;
    }

    @Test
    void schoolEmailRegistersButIsNotVerifiedUntilMailboxConfirmation() throws Exception {
        String response = register("sv01@student.hcmue.edu.vn");
        JsonNode data = objectMapper.readTree(response).path("data");
        // Ten mien khop chi xac dinh truong, khong phai xac minh hop thu (D6).
        org.junit.jupiter.api.Assertions.assertFalse(data.path("user").path("emailVerified").asBoolean());
        org.junit.jupiter.api.Assertions.assertEquals("HCMUE", data.path("user").path("universityCode").asText());
    }

    @Test
    void personalEmailCannotRegister() throws Exception {
        String body = """
                {"email":"sv02@gmail.com","password":"matkhau123","displayName":"Email Ca Nhan"}
                """;
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("EMAIL_DOMAIN_NOT_ALLOWED"));
    }

    @Test
    void duplicateEmailIsRejected() throws Exception {
        register("sv03@student.hcmue.edu.vn");
        String body = """
                {"email":"sv03@student.hcmue.edu.vn","password":"matkhau123","displayName":"Trùng Email"}
                """;
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        register("sv04@student.hcmue.edu.vn");
        String body = """
                {"email":"sv04@student.hcmue.edu.vn","password":"saimatkhau"}
                """;
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @NullSource
    @EmptySource
    @ValueSource(strings = "   ")
    void registrationRejectsNullOrBlankPassword(String password) throws Exception {
        ObjectNode body = objectMapper.createObjectNode()
                .put("email", "blank-password@student.hcmue.edu.vn")
                .put("displayName", "Sinh Viên");
        if (password == null) body.putNull("password");
        else body.put("password", password);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @ParameterizedTest
    @NullSource
    @EmptySource
    @ValueSource(strings = "   ")
    void registrationRejectsNullOrBlankDisplayName(String displayName) throws Exception {
        ObjectNode body = objectMapper.createObjectNode()
                .put("email", "blank-name@student.hcmue.edu.vn")
                .put("password", "matkhau123");
        if (displayName == null) body.putNull("displayName");
        else body.put("displayName", displayName);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void refreshRotatesAndReuseIsRejected() throws Exception {
        String response = register("sv05@student.hcmue.edu.vn");
        String refreshToken = objectMapper.readTree(response).path("data").path("refreshToken").asText();
        String body = """
                {"refreshToken":"%s"}
                """.formatted(refreshToken);
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meRequiresAuthentication() throws Exception {
        MvcResult unauthenticated = mockMvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertTrue(unauthenticated.getResponse().getContentType().contains("charset=UTF-8"));
        JsonNode error = objectMapper.readTree(
                new String(unauthenticated.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8));
        assertEquals("Vui lòng đăng nhập", error.path("error").path("message").asText());

        String response = register("sv06@student.hcmue.edu.vn");
        String accessToken = objectMapper.readTree(response).path("data").path("accessToken").asText();
        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("sv06@student.hcmue.edu.vn"));
    }
}
