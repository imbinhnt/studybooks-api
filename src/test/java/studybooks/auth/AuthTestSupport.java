package studybooks.auth;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

public final class AuthTestSupport {

    private AuthTestSupport() {}

    public static String registerAndVerify(MockMvc mockMvc, ObjectMapper objectMapper,
                                           EmailService emailService, String email) throws Exception {
        reset(emailService);
        String request = """
                {"email":"%s","password":"matkhau123","displayName":"Sinh Viên"}
                """.formatted(email);
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        ArgumentCaptor<String> otp = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendVerificationEmail(eq(email), otp.capture(), org.mockito.ArgumentMatchers.anyString());
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", email, "otp", otp.getValue()))))
                .andExpect(status().isNoContent());
        return objectMapper.readTree(response).path("data").path("accessToken").asText();
    }

    public static JsonNode registerUnverified(MockMvc mockMvc, ObjectMapper objectMapper,
                                              EmailService emailService, String email) throws Exception {
        reset(emailService);
        String request = """
                {"email":"%s","password":"matkhau123","displayName":"Sinh Viên"}
                """.formatted(email);
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).path("data");
    }
}
