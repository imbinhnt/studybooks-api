package studybooks.auth;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.catalog.entity.University;
import studybooks.catalog.repository.UniversityRepository;
import studybooks.common.ApiException;

@Service
public class AuthService {

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final UniversityRepository universities;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final EmailVerificationService emailVerificationService;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens,
                       UniversityRepository universities, PasswordEncoder passwordEncoder, JwtService jwtService,
                       EmailVerificationService emailVerificationService) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.universities = universities;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.emailVerificationService = emailVerificationService;
    }

    public record AuthResult(String accessToken, String refreshToken, User user) {}

    @Transactional
    public AuthResult register(String email, String password, String displayName) {
        String normalized = email.trim().toLowerCase();
        if (users.existsByEmail(normalized)) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", "Email đã được đăng ký");
        }
        University university = matchUniversity(normalized);
        if (university == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMAIL_DOMAIN_NOT_ALLOWED",
                    "Chỉ chấp nhận email sinh viên có đuôi @student.hcmue.edu.vn.");
        }
        // Ten mien khop khong phai xac minh hop thu; emailVerified chi bat sau OTP.
        User user = new User(normalized, passwordEncoder.encode(password), displayName.trim(),
                university, false);
        users.save(user);
        emailVerificationService.issueForRegistration(user);
        return issueTokens(user);
    }

    @Transactional
    public AuthResult login(String email, String password) {
        User user = users.findByEmail(email.trim().toLowerCase())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng"));
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng");
        }
        return issueTokens(user);
    }

    @Transactional
    public AuthResult refresh(String rawRefreshToken) {
        RefreshToken token = refreshTokens.findByTokenHash(jwtService.hash(rawRefreshToken))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Phiên đăng nhập không hợp lệ"));
        if (!token.isActive()) {
            // Token đã bị thu hồi mà vẫn được dùng lại: coi như bị đánh cắp, thu hồi mọi phiên của người dùng
            refreshTokens.findByUserAndRevokedAtIsNull(token.getUser()).forEach(RefreshToken::revoke);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_REUSED", "Phiên đăng nhập đã bị thu hồi");
        }
        token.revoke();
        return issueTokens(token.getUser());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokens.findByTokenHash(jwtService.hash(rawRefreshToken)).ifPresent(RefreshToken::revoke);
    }

    private AuthResult issueTokens(User user) {
        String raw = jwtService.newRefreshToken();
        refreshTokens.save(new RefreshToken(user, jwtService.hash(raw), Instant.now().plus(30, ChronoUnit.DAYS)));
        return new AuthResult(jwtService.createAccessToken(user), raw, user);
    }

    private University matchUniversity(String email) {
        String domain = email.substring(email.indexOf('@') + 1);
        if (!domain.equals("student.hcmue.edu.vn")) {
            return null;
        }
        return universities.findAll().stream()
                .filter(u -> "HCMUE".equals(u.getCode()))
                .filter(u -> Arrays.stream(u.getEmailDomains().split(","))
                        .map(String::trim)
                        .anyMatch(domain::equals))
                .findFirst()
                .orElse(null);
    }
}
