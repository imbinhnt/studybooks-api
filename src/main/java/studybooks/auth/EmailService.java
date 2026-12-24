package studybooks.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import jakarta.mail.MessagingException;
import java.util.regex.Pattern;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final Pattern STUDENT_EMAIL = Pattern.compile(
            "^[^@\\s]+@student\\.hcmue\\.edu\\.vn$", Pattern.CASE_INSENSITIVE);

    private final JavaMailSender mailSender;
    private final Environment environment;
    private final String smtpHost;
    private final String smtpUser;
    private final String smtpPass;
    private final String mailFrom;
    private final boolean otpLoggingEnabled;

    public EmailService(JavaMailSender mailSender, Environment environment,
                        @Value("${spring.mail.host:}") String smtpHost,
                        @Value("${spring.mail.username:}") String smtpUser,
                        @Value("${spring.mail.password:}") String smtpPass,
                        @Value("${app.mail.from:}") String mailFrom,
                        @Value("${app.mail.log-otp-enabled:false}") boolean otpLoggingEnabled) {
        this.mailSender = mailSender;
        this.environment = environment;
        this.smtpHost = smtpHost;
        this.smtpUser = smtpUser;
        this.smtpPass = smtpPass;
        this.mailFrom = mailFrom;
        this.otpLoggingEnabled = otpLoggingEnabled;
    }

    public void sendVerificationEmail(String recipient, String otp, String verificationUrl) {
        if (!isStudentEmail(recipient)) {
            throw new EmailDeliveryException("Only @student.hcmue.edu.vn recipients are allowed", null);
        }
        boolean developmentProfile = environment.acceptsProfiles(Profiles.of("dev", "local"));
        boolean smtpCredentialsConfigured = isConfigured(smtpUser) && isConfigured(smtpPass);
        if (developmentProfile && otpLoggingEnabled && !smtpCredentialsConfigured) {
            log.info("\n========== [DEV ONLY] EMAIL OTP ==========\n"
                        + "Email       : {}\n"
                        + "OTP         : {}\n"
                        + "Verify link : {}\n"
                        + "==========================================",
                    recipient, otp, verificationUrl);
            return;
        }
        if (smtpHost.isBlank() || !smtpCredentialsConfigured) {
            throw new EmailDeliveryException(
                    "SMTP_HOST, SMTP_USER, and SMTP_PASS must be configured outside dev/local", null);
        }
        if (mailFrom.isBlank()) {
            throw new EmailDeliveryException("MAIL_FROM is required to send verification emails", null);
        }
        if (!isStudentEmail(smtpUser) || !isStudentEmail(mailFrom)) {
            throw new EmailDeliveryException(
                    "SMTP_USER and MAIL_FROM must use @student.hcmue.edu.vn", null);
        }

        try {
            var message = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(mailFrom);
            helper.setTo(recipient);
            helper.setSubject("Mã xác minh email StudyBooks");
            helper.setText("""
                    Chào bạn,

                    Mã xác minh email StudyBooks của bạn là: %s
                    Mã có hiệu lực trong 60 giây.

                    Mở trang xác minh để nhập mã:
                    %s

                    Nếu bạn không tạo tài khoản StudyBooks, hãy bỏ qua email này.
                    """.formatted(otp, verificationUrl), """
                    <!doctype html>
                    <html lang="vi">
                      <body style="margin:0;padding:24px;background:#f4f7f6;font-family:Arial,Helvetica,sans-serif;color:#173b3d">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:560px;margin:0 auto;background:#ffffff;border-radius:16px">
                          <tr><td style="padding:32px">
                            <h1 style="margin:0 0 16px;font-size:24px">Xác minh email StudyBooks</h1>
                            <p style="font-size:16px;line-height:1.5">Nhập mã 6 chữ số bên dưới để xác minh email trường của bạn.</p>
                            <p style="margin:24px 0;padding:16px;background:#f4f7f6;border-radius:12px;text-align:center;font-size:36px;font-weight:700;letter-spacing:8px">%s</p>
                            <p style="font-size:14px;line-height:1.5">Mã này chỉ có hiệu lực trong <strong>60 giây</strong>.</p>
                            <p style="margin:24px 0">
                              <a href="%s" style="display:inline-block;padding:12px 20px;border-radius:24px;background:#f4c95d;color:#173b3d;font-weight:700;text-decoration:none">Mở trang xác minh</a>
                            </p>
                            <p style="font-size:13px;line-height:1.5;color:#52666a">Nếu nút không mở được, sao chép liên kết này vào trình duyệt:<br><a href="%s" style="color:#176b68;word-break:break-all">%s</a></p>
                            <p style="font-size:13px;color:#52666a">Nếu bạn không tạo tài khoản StudyBooks, hãy bỏ qua email này.</p>
                          </td></tr>
                        </table>
                      </body>
                    </html>
                    """.formatted(escapeHtml(otp), escapeHtml(verificationUrl),
                    escapeHtml(verificationUrl), escapeHtml(verificationUrl)));
            mailSender.send(message);
        } catch (MessagingException | MailException exception) {
            throw new EmailDeliveryException("Unable to send the email verification message", exception);
        }
    }

    private boolean isConfigured(String value) {
        if (value == null || value.isBlank()) return false;
        String normalized = value.toLowerCase(Locale.ROOT);
        return !normalized.contains("your-")
                && !normalized.contains("placeholder")
                && !normalized.contains("example")
                && !normalized.contains("change-me")
                && !normalized.contains("replace-with");
    }

    private boolean isStudentEmail(String address) {
        return address != null && STUDENT_EMAIL.matcher(address.trim()).matches();
    }

    private String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
