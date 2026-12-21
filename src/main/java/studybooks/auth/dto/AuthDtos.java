package studybooks.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
            @Email(message = "Email không hợp lệ") @NotBlank(message = "Email không được trống") String email,
            @Size(min = 8, message = "Mật khẩu tối thiểu 8 ký tự") String password,
            @Size(min = 2, max = 120, message = "Tên hiển thị từ 2 đến 120 ký tự") String displayName) {}

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {}

    public record UpdateProfileRequest(String displayName) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record UserView(Long id, String email, String displayName, boolean emailVerified,
                           String universityCode, String role) {}

    public record AuthView(String accessToken, String refreshToken, UserView user) {}
}
