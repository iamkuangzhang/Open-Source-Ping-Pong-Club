package org.opensourcepingpong.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.UUID;
import org.opensourcepingpong.common.api.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class ContactIdentityController {
    private final ContactIdentityService contacts;
    ContactIdentityController(ContactIdentityService contacts) { this.contacts=contacts; }

    @PostMapping("/auth/register")
    ApiResponse<AuthDtos.TokenResponse> register(@Valid @RequestBody AuthDtos.RegisterRequest data) { return ApiResponse.ok(contacts.register(data)); }
    @PostMapping("/auth/recovery/code")
    ApiResponse<Challenge> recoveryCode(@Valid @RequestBody Address data,HttpServletRequest request) {
        return ApiResponse.ok(new Challenge(contacts.sendRecovery(data.address(),request.getRemoteAddr())));
    }
    @PostMapping("/auth/recovery")
    ApiResponse<Void> recovery(@Valid @RequestBody Reset data) { contacts.reset(data); return ApiResponse.ok(null); }

    @GetMapping("/users/me/login-contacts")
    ApiResponse<ContactIdentityService.Contacts> contacts(@AuthenticationPrincipal AuthPrincipal user) {
        return ApiResponse.ok(contacts.contacts(user.userId()));
    }
    @PostMapping("/users/me/login-contacts/code")
    ApiResponse<Challenge> bindingCode(@AuthenticationPrincipal AuthPrincipal user,@Valid @RequestBody Address data,HttpServletRequest request) {
        return ApiResponse.ok(new Challenge(contacts.sendBinding(user.userId(),data.address(),request.getRemoteAddr())));
    }
    @PutMapping("/users/me/login-contacts")
    ApiResponse<ContactIdentityService.Contacts> bind(@AuthenticationPrincipal AuthPrincipal user,@Valid @RequestBody Binding data) {
        return ApiResponse.ok(contacts.bind(user.userId(),data));
    }

    record Address(@NotBlank @Size(max=254) String address) { @Override public String toString(){ return "Address[REDACTED]"; } }
    record Challenge(UUID challengeId) {}
    record Binding(@NotBlank @Size(max=254) String address,@NotNull UUID challengeId,
        @NotBlank @Pattern(regexp="[0-9]{6}") String code,@NotBlank @Size(max=72) String password) {
        @Override public String toString(){ return "Binding[REDACTED]"; }
    }
    record Reset(@NotBlank @Size(max=254) String address,@NotNull UUID challengeId,
        @NotBlank @Pattern(regexp="[0-9]{6}") String code,@NotBlank @Size(min=8,max=72) String password) {
        @Override public String toString(){ return "Reset[REDACTED]"; }
    }
}
