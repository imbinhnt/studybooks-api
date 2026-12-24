package studybooks.auth;

import jakarta.validation.Valid;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.auth.dto.AuthDtos.AuthView;
import studybooks.auth.dto.AuthDtos.LoginRequest;
import studybooks.auth.dto.AuthDtos.RefreshRequest;
import studybooks.auth.dto.AuthDtos.RegisterRequest;
import studybooks.auth.dto.AuthDtos.ResendVerificationRequest;
import studybooks.auth.dto.AuthDtos.UserView;
import studybooks.auth.dto.AuthDtos.VerifyEmailRequest;
import studybooks.common.ApiException;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AuthService authService;
    private final UserRepository users;
    private final EmailVerificationService emailVerificationService;

    public AuthController(AuthService authService, UserRepository users,
                          EmailVerificationService emailVerificationService) {
        this.authService = authService;
        this.users = users;
        this.emailVerificationService = emailVerificationService;
    }



    @PostMapping("/auth/register")
    public ResponseEntity<Map<String, Object>> register(@Valid @RequestBody RegisterRequest req) {
        AuthService.AuthResult result = authService.register(req.email(), req.password(), req.displayName());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data", view(result)));
    }

    @PostMapping("/auth/login")
    public Map<String, Object> login(@Valid @RequestBody LoginRequest req) {
        return Map.of("data", view(authService.login(req.email(), req.password())));
    }

    @PostMapping("/auth/refresh")
    public Map<String, Object> refresh(@Valid @RequestBody RefreshRequest req) {
        return Map.of("data", view(authService.refresh(req.refreshToken())));
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest req) {
        authService.logout(req.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/verify-email")
    public ResponseEntity<Void> verifyEmail(@Valid @RequestBody VerifyEmailRequest req) {
        emailVerificationService.verify(req.email(), req.otp());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/resend-verification")
    public ResponseEntity<?> resendVerification(Authentication authentication,
                                                @Valid @RequestBody ResendVerificationRequest req) {
        if (authentication != null && authentication.getPrincipal() instanceof Long userId) {
            emailVerificationService.resend(userId, req.email());
            return ResponseEntity.noContent().build();
        }
        try {
            emailVerificationService.resendIfEligible(req.email());
        } catch (EmailDeliveryException exception) {
            log.error("Anonymous email verification resend delivery failed", exception);
        }
        return ResponseEntity.accepted()
                .body(Map.of("data", Map.of("message",
                        "Nếu email có tài khoản chưa xác minh và đủ điều kiện, mã OTP sẽ được gửi.")));
    }

    @GetMapping({"/me", "/auth/me"})
    public Map<String, Object> me(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        User user = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Người dùng không tồn tại"));
        return Map.of("data", userView(user));
    }

    private AuthView view(AuthService.AuthResult result) {
        return new AuthView(result.accessToken(), result.refreshToken(), userView(result.user()));
    }

    private UserView userView(User user) {
        return new UserView(user.getId(), user.getEmail(), user.getDisplayName(), user.isEmailVerified(),
                user.getUniversity() != null ? user.getUniversity().getCode() : null, user.getRole());
    }
}
