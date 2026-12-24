package studybooks.auth;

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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class AuthControllerTest {

    private record RegisteredUser(String accessToken, String otp) {}

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private EmailService emailService;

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
    void studentHcmueEmailRegisters() throws Exception {
        JsonNode data = objectMapper.readTree(register("sv-root@student.hcmue.edu.vn")).path("data");
        assertFalse(data.path("user").path("emailVerified").asBoolean());
        assertEquals("HCMUE", data.path("user").path("universityCode").asText());
    }

    @Test
    void plainHcmueDomainIsRejected() throws Exception {
        String body = """
                {"email":"sv@hcmue.edu.vn","password":"matkhau123","displayName":"Email Sai Domain"}
                """;
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void registrationStoresOnlyHashedSixDigitOtpAndSendsVerifyPageLink() throws Exception {
        String email = "verify-hash@student.hcmue.edu.vn";
        reset(emailService);
        JsonNode data = objectMapper.readTree(register(email)).path("data");
        org.mockito.ArgumentCaptor<String> otp = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<String> url = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(emailService).sendVerificationEmail(eq(email), otp.capture(), url.capture());
        String rawOtp = otp.getValue();
        String storedHash = jdbcTemplate.queryForObject("""
                SELECT otp_hash FROM email_verification_otps
                WHERE user_id = (SELECT id FROM users WHERE email = ?)
                """, String.class, email);

        assertFalse(data.path("user").path("emailVerified").asBoolean());
        assertTrue(rawOtp.matches("\\d{6}"));
        assertNotEquals(rawOtp, storedHash);
        assertEquals(jwtService.hash(rawOtp), storedHash);
        assertEquals(64, storedHash.length());
        long expirySeconds = jdbcTemplate.queryForObject("""
                SELECT EXTRACT(EPOCH FROM (expires_at - created_at))::BIGINT
                FROM email_verification_otps
                WHERE user_id = (SELECT id FROM users WHERE email = ?)
                """, Long.class, email);
        assertTrue(expirySeconds >= 60 && expirySeconds <= 61);
        var link = org.springframework.web.util.UriComponentsBuilder.fromUriString(url.getValue())
                .build(true);
        assertEquals("/verify-email", link.getPath());
        assertEquals(email, link.getQueryParams().getFirst("email"));
        assertFalse(url.getValue().contains(rawOtp));
    }

    @Test
    void personalEmailCannotRegister() throws Exception {
        String body = """
                {"email":"sv02@gmail.com","password":"matkhau123","displayName":"Email Ca Nhan"}
                """;
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    @Test
    void nestedUnapprovedSchoolDomainCannotRegister() throws Exception {
        String body = """
                {"email":"sv@nested.hcmue.edu.vn","password":"matkhau123","displayName":"Email Sai Domain"}
                """;
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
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
    void validSixDigitOtpVerifiesEmailAndRejectsReuse() throws Exception {
        String email = "verify-valid@student.hcmue.edu.vn";
        RegisteredUser registered = registerWithOtp(email);
        String body = objectMapper.writeValueAsString(java.util.Map.of("email", email, "otp", registered.otp()));
        mockMvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + registered.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emailVerified").value(true));
        assertTrue(jdbcTemplate.queryForObject("""
                SELECT used_at IS NOT NULL FROM email_verification_otps WHERE otp_hash = ?
                """, Boolean.class, jwtService.hash(registered.otp())));
        mockMvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
    }

    @Test
    void invalidAndExpiredOtpsReturnSpecificErrors() throws Exception {
        mockMvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"missing@student.hcmue.edu.vn\",\"otp\":\"123456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));

        String email = "verify-expired@student.hcmue.edu.vn";
        String otp = registerWithOtp(email).otp();
        jdbcTemplate.update("UPDATE email_verification_otps SET expires_at = now() - interval '1 second' WHERE otp_hash = ?",
                jwtService.hash(otp));
        mockMvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", email, "otp", otp))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_EXPIRED"));
    }

    @Test
    void resendEnforcesCooldownAndInvalidatesPreviousOtp() throws Exception {
        String email = "verify-resend@student.hcmue.edu.vn";
        RegisteredUser registered = registerWithOtp(email);
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .header("Authorization", "Bearer " + registered.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", email))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("OTP_RESEND_COOLDOWN"));
        jdbcTemplate.update("""
                UPDATE email_verification_otps SET created_at = now() - interval '61 seconds'
                WHERE user_id = (SELECT id FROM users WHERE email = ?) AND is_resend = FALSE
                """, email);
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .header("Authorization", "Bearer " + registered.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", email))))
                .andExpect(status().isNoContent());
        org.mockito.ArgumentCaptor<String> resentOtp = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(emailService, org.mockito.Mockito.times(2)).sendVerificationEmail(
                eq(email), resentOtp.capture(), org.mockito.ArgumentMatchers.anyString());
        String newOtp = resentOtp.getAllValues().get(1);
        assertTrue(newOtp.matches("\\d{6}"));
        assertEquals(jwtService.hash(newOtp), jdbcTemplate.queryForObject("""
                SELECT otp_hash FROM email_verification_otps
                WHERE user_id = (SELECT id FROM users WHERE email = ?)
                ORDER BY created_at DESC LIMIT 1
                """, String.class, email));
        assertTrue(jdbcTemplate.queryForObject("""
                SELECT used_at IS NOT NULL FROM email_verification_otps WHERE otp_hash = ?
                """, Boolean.class, jwtService.hash(registered.otp())));
    }

    @Test
    void anonymousResendUsesGenericResponseForUnknownAndCoolingDownEmails() throws Exception {
        String registeredEmail = "anonymous-resend@student.hcmue.edu.vn";
        registerWithOtp(registeredEmail);
        reset(emailService);

        MvcResult unknownEmail = mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@student.hcmue.edu.vn\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        MvcResult existingEmail = mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", registeredEmail))))
                .andExpect(status().isAccepted())
                .andReturn();

        assertEquals(unknownEmail.getResponse().getContentAsString(),
                existingEmail.getResponse().getContentAsString());
        org.mockito.Mockito.verifyNoInteractions(emailService);
    }

    @Test
    void authenticatedResendRejectsAnEmailDifferentFromTheCurrentUser() throws Exception {
        String email = "resend-owner@student.hcmue.edu.vn";
        String accessToken = registerWithOtp(email).accessToken();
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"someone-else@student.hcmue.edu.vn\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VERIFICATION_EMAIL_MISMATCH"));
    }

    @Test
    void resendEnforcesTenRequestsPerHour() throws Exception {
        String email = "verify-limit@student.hcmue.edu.vn";
        String accessToken = registerWithOtp(email).accessToken();
        jdbcTemplate.update("""
                UPDATE email_verification_otps SET created_at = now() - interval '61 seconds'
                WHERE user_id = (SELECT id FROM users WHERE email = ?) AND is_resend = FALSE
                """, email);
        for (int i = 0; i < 10; i++) {
            if (i > 0) {
                jdbcTemplate.update("""
                        UPDATE email_verification_otps SET created_at = now() - interval '61 seconds'
                        WHERE is_resend = TRUE AND user_id = (SELECT id FROM users WHERE email = ?)
                        """, email);
            }
            mockMvc.perform(post("/api/v1/auth/resend-verification")
                            .header("Authorization", "Bearer " + accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(java.util.Map.of("email", email))))
                    .andExpect(status().isNoContent());
        }
        jdbcTemplate.update("""
                UPDATE email_verification_otps SET created_at = now() - interval '61 seconds'
                WHERE is_resend = TRUE AND user_id = (SELECT id FROM users WHERE email = ?)
                """, email);
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", email))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error.code").value("OTP_RESEND_LIMIT"));
    }

    @Test
    void wrongOtpIsCountedAndFifthAttemptInvalidatesIt() throws Exception {
        String email = "verify-attempts@student.hcmue.edu.vn";
        RegisteredUser registered = registerWithOtp(email);
        String wrongOtp = registered.otp().equals("000000") ? "000001" : "000000";
        for (int attempt = 1; attempt <= 4; attempt++) {
            mockMvc.perform(post("/api/v1/auth/verify-email")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(java.util.Map.of("email", email, "otp", wrongOtp))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
        }
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", email, "otp", wrongOtp))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_MAX_ATTEMPTS"));

        assertEquals(5, jdbcTemplate.queryForObject("""
                SELECT attempt_count FROM email_verification_otps
                WHERE user_id = (SELECT id FROM users WHERE email = ?)
                """, Integer.class, email));
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("email", email, "otp", registered.otp()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("OTP_INVALID"));
    }

    @Test
    void verificationRequiresExactlySixDigits() throws Exception {
        mockMvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"sv@student.hcmue.edu.vn\",\"otp\":\"12345\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    }

    private RegisteredUser registerWithOtp(String email) throws Exception {
        reset(emailService);
        JsonNode data = objectMapper.readTree(register(email)).path("data");
        org.mockito.ArgumentCaptor<String> otp = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<String> url = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(emailService).sendVerificationEmail(eq(email), otp.capture(), url.capture());
        assertTrue(otp.getValue().matches("\\d{6}"));
        return new RegisteredUser(data.path("accessToken").asText(), otp.getValue());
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
