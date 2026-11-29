package com.vault.auth;

import com.vault.user.UserView;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request and response bodies for /api/auth. Validation rules sit on the fields. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record SignupRequest(
            @NotBlank @Size(min = 2, max = 80) String fullName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank String phone,
            // BCrypt only looks at the first 72 bytes, so longer passwords would be silently cut
            @NotBlank @Size(min = 8, max = 72, message = "must be 8 to 72 characters") String password) {
    }

    /** {@code login} is an email or a phone number. */
    public record LoginRequest(@NotBlank String login, @NotBlank String password) {
    }

    public record AuthResponse(String accessToken, String tokenType, long expiresInSeconds, UserView user) {
    }
}
