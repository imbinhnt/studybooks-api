package studybooks.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;
import studybooks.common.ApiException;

@Service
public class EmailVerificationService {

    private static final Duration OTP_TTL = Duration.ofSeconds(60);
    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    private static final Duration RESEND_WINDOW = Duration.ofHours(1);
    private static final long MAX_RESENDS_PER_HOUR = 10;
    private static final int MAX_OTP_ATTEMPTS = 5;

    private final EmailVerificationTokenRepository tokens;
    private final UserRepository users;
    private final EmailService emailService;
    private final SecureRandom secureRandom = new SecureRandom();
    private final String frontendUrl;

    public EmailVerificationService(EmailVerificationTokenRepository tokens, UserRepository users,
                                    EmailService emailService,
                                    @Value("${app.mail.frontend-url:http://localhost:3000}") String frontendUrl) {
        this.tokens = tokens;
        this.users = users;
        this.emailService = emailService;
        this.frontendUrl = frontendUrl;
    }

    @Transactional
    public void issueForRegistration(User user) {
        issue(user, false);
    }

    @Transactional
    public void resend(long userId, String requestedEmail) {
        User user = users.findByIdForUpdate(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Người dùng không tồn tại"));
        if (!user.getEmail().equals(requestedEmail.trim().toLowerCase(Locale.ROOT))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VERIFICATION_EMAIL_MISMATCH",
                    "Email không khớp với tài khoản đang đăng nhập");
        }
        if (user.isEmailVerified()) return;

        Instant now = Instant.now();
        ensureCanResend(user, now);

        tokens.invalidateUnusedByUser(user, now);
        issue(user, true);
    }

    @Transactional
    public void resendIfEligible(String email) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = users.findByEmailForUpdate(normalizedEmail).orElse(null);
        if (user == null || user.isEmailVerified()) return;

        Instant now = Instant.now();
        if (!isResendAllowed(user, now)) return;
        tokens.invalidateUnusedByUser(user, now);
        issue(user, true);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public void verify(String email, String otp) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = users.findByEmailForUpdate(normalizedEmail)
                .orElseThrow(() -> invalidOtp());
        EmailVerificationToken token = tokens.findFirstByUserAndUsedAtIsNullOrderByCreatedAtDesc(user)
                .orElseThrow(() -> invalidOtp());
        Instant now = Instant.now();
        if (!token.getExpiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_EXPIRED",
                    "Mã OTP đã hết hạn. Hãy yêu cầu gửi mã mới");
        }
        if (token.getAttemptCount() >= MAX_OTP_ATTEMPTS) {
            token.markUsed(now);
            tokens.save(token);
            throw maxAttemptsReached();
        }

        if (!MessageDigest.isEqual(hash(otp).getBytes(StandardCharsets.US_ASCII),
                token.getOtpHash().getBytes(StandardCharsets.US_ASCII))) {
            token.incrementAttemptCount();
            if (token.getAttemptCount() >= MAX_OTP_ATTEMPTS) {
                token.markUsed(now);
                tokens.save(token);
                throw maxAttemptsReached();
            }
            tokens.save(token);
            throw invalidOtp();
        }

        if (tokens.consumeIfValid(token.getOtpHash(), now) != 1) {
            throw invalidOtp();
        }
        user.setEmailVerified(true);
        users.save(user);
    }

    public void requireVerified(User user) {
        if (!user.isEmailVerified()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED",
                    "Hãy xác minh email trường trước khi đăng tin hoặc đặt mua sách");
        }
    }

    private void issue(User user, boolean resend) {
        String otp = String.format(Locale.ROOT, "%06d", secureRandom.nextInt(1_000_000));
        Instant now = Instant.now();
        Instant expiresAt = now.plus(OTP_TTL);
        tokens.save(new EmailVerificationToken(user, hash(otp), expiresAt, now, resend));

        String verificationUrl = UriComponentsBuilder.fromUriString(frontendUrl)
                .path("/verify-email")
                .queryParam("email", user.getEmail())
                .queryParam("expiresAt", expiresAt.toEpochMilli())
                .build().encode()
                .toUriString();
        emailService.sendVerificationEmail(user.getEmail(), otp, verificationUrl);
    }

    private void ensureCanResend(User user, Instant now) {
        if (tokens.findFirstByUserOrderByCreatedAtDesc(user)
                .filter(last -> last.getCreatedAt().isAfter(now.minus(RESEND_COOLDOWN))).isPresent()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_RESEND_COOLDOWN",
                    "Hãy chờ ít nhất 60 giây trước khi gửi lại email xác minh");
        }
        if (tokens.countByUserAndResendTrueAndCreatedAtAfter(user, now.minus(RESEND_WINDOW)) >= MAX_RESENDS_PER_HOUR) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_RESEND_LIMIT",
                    "Bạn đã đạt giới hạn 10 email xác minh trong một giờ");
        }
    }

    private boolean isResendAllowed(User user, Instant now) {
        return tokens.findFirstByUserOrderByCreatedAtDesc(user)
                .filter(last -> last.getCreatedAt().isAfter(now.minus(RESEND_COOLDOWN))).isEmpty()
                && tokens.countByUserAndResendTrueAndCreatedAtAfter(user, now.minus(RESEND_WINDOW))
                < MAX_RESENDS_PER_HOUR;
    }

    private String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private ApiException invalidOtp() {
        return new ApiException(HttpStatus.BAD_REQUEST, "OTP_INVALID", "Mã OTP không đúng hoặc không còn hiệu lực");
    }

    private ApiException maxAttemptsReached() {
        return new ApiException(HttpStatus.BAD_REQUEST, "OTP_MAX_ATTEMPTS",
                "Bạn đã nhập sai mã OTP 5 lần. Hãy yêu cầu gửi mã mới");
    }
}
