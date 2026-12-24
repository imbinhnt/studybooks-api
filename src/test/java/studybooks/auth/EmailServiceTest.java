package studybooks.auth;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mail.javamail.JavaMailSender;

class EmailServiceTest {

    @Test
    void rejectsNonStudentRecipientBeforeLoggingOrSending() {
        EmailService emailService = new EmailService(
                mock(JavaMailSender.class),
                mock(Environment.class),
                "smtp.office365.com",
                "sender@student.hcmue.edu.vn",
                "placeholder-secret",
                "sender@student.hcmue.edu.vn",
                false);

        assertThrows(EmailDeliveryException.class, () -> emailService.sendVerificationEmail(
                "student@hcmue.edu.vn", "123456", "http://localhost:3000/verify-email"));
    }

    @Test
    void doesNotLogOtpInDevelopmentWithoutExplicitOptIn() {
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(Profiles.of("dev", "local"))).thenReturn(true);
        EmailService emailService = new EmailService(
                mock(JavaMailSender.class),
                environment,
                "smtp.office365.com",
                "your-account@student.hcmue.edu.vn",
                "your-app-password-here",
                "your-account@student.hcmue.edu.vn",
                false);

        assertThrows(EmailDeliveryException.class, () -> emailService.sendVerificationEmail(
                "student@student.hcmue.edu.vn", "123456", "http://localhost:3000/verify-email"));
    }
}
