package studybooks.auth;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.auth.dto.AuthDtos.AuthView;
import studybooks.auth.dto.AuthDtos.LoginRequest;
import studybooks.auth.dto.AuthDtos.RefreshRequest;
import studybooks.auth.dto.AuthDtos.UpdateProfileRequest;
import studybooks.auth.dto.AuthDtos.RegisterRequest;
import studybooks.auth.dto.AuthDtos.UserView;
import studybooks.common.ApiException;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthService authService;
    private final UserRepository users;

    public AuthController(AuthService authService, UserRepository users) {
        this.authService = authService;
        this.users = users;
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

    @GetMapping("/me")
    public Map<String, Object> me(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        User user = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Người dùng không tồn tại"));
        return Map.of("data", userView(user));
    }

    @PutMapping("/me/profile")
    public Map<String, Object> updateProfile(Authentication authentication,
                                             @RequestBody(required = false) UpdateProfileRequest req) {
        Long userId = (Long) authentication.getPrincipal();
        User user = authService.updateDisplayName(userId, req == null ? null : req.displayName());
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
