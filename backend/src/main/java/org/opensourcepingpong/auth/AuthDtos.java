package org.opensourcepingpong.auth;

import jakarta.validation.constraints.*;

public final class AuthDtos {
    private AuthDtos() {}
    public record RegisterRequest(@NotBlank @Size(max=16) String phone, @NotBlank @Size(min=8,max=72) String password,
        @NotBlank @Size(max=40) String nickname) {
        @Override public String toString() { return "RegisterRequest[REDACTED]"; }
    }
    public record LoginRequest(@NotBlank @Size(max=254) String identifier, @NotBlank @Size(max=72) String password) {
        @Override public String toString() { return "LoginRequest[REDACTED]"; }
    }
    public record RefreshRequest(@NotBlank String refreshToken) {
        @Override public String toString() { return "RefreshRequest[refreshToken=[REDACTED]]"; }
    }
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min=8,max=72) String newPassword) {
        @Override public String toString() { return "ChangePasswordRequest[REDACTED]"; }
    }
    public record TokenResponse(String accessToken, String refreshToken, long expiresIn) {
        @Override public String toString() { return "TokenResponse[accessToken=[REDACTED], refreshToken=[REDACTED], expiresIn="+expiresIn+"]"; }
    }
}
