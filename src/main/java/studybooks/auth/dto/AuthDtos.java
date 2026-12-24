package studybooks.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
            @Email(message = "Email không hợp lệ")
            @NotBlank(message = "Email không được trống")
            @Pattern(regexp = "^[^@\\s]+@student\\.hcmue\\.edu\\.vn$",
                    message = "Email phải có đuôi @student.hcmue.edu.vn")
            String email,
            @NotBlank @Size(min = 8, message = "Mật khẩu tối thiểu 8 ký tự") String password,
            @NotBlank @Size(min = 2, max = 120, message = "Tên hiển thị từ 2 đến 120 ký tự") String displayName) {}

    public record LoginRequest(
            @Email(message = "Email không hợp lệ") @NotBlank
            @Pattern(regexp = "^[^@\\s]+@student\\.hcmue\\.edu\\.vn$",
                    message = "Email phải có đuôi @student.hcmue.edu.vn")
            String email,
            @NotBlank String password) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record VerifyEmailRequest(
            @Email(message = "Email không hợp lệ") @NotBlank
            @Pattern(regexp = "^[^@\\s]+@student\\.hcmue\\.edu\\.vn$",
                    message = "Email phải có đuôi @student.hcmue.edu.vn")
            String email,
            @NotBlank @Pattern(regexp = "\\d{6}", message = "Mã xác minh phải gồm đúng 6 chữ số") String otp) {}

    public record ResendVerificationRequest(
            @Email @NotBlank
            @Pattern(regexp = "^[^@\\s]+@student\\.hcmue\\.edu\\.vn$",
                    message = "Email phải có đuôi @student.hcmue.edu.vn")
            String email) {}

    public record UserView(Long id, String email, String displayName, boolean emailVerified,
                           String universityCode, String role) {}

    public record AuthView(String accessToken, String refreshToken, UserView user) {}
}
