package org.opensourcepingpong.membership;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class MembershipController {
    private final MembershipService service;
    private final MemberQrService qr;

    public MembershipController(MembershipService service, MemberQrService qr) {
        this.service = service;
        this.qr = qr;
    }

    @PostMapping("/membership/applications")
    ApiResponse<MembershipService.ApplicationView> apply(@AuthenticationPrincipal AuthPrincipal operator,
            @Valid @RequestBody MembershipService.ApplyRequest request) {
        return ApiResponse.ok(service.apply(operator.userId(), request));
    }

    @GetMapping("/membership/applications/me")
    ApiResponse<MembershipService.ApplicationView> mine(@AuthenticationPrincipal AuthPrincipal operator) {
        return ApiResponse.ok(service.mine(operator.userId()));
    }

    @PostMapping("/membership/applications/{id}/withdraw")
    ApiResponse<MembershipService.ApplicationView> withdraw(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID id) {
        return ApiResponse.ok(service.withdraw(operator.userId(), id));
    }

    @PostMapping("/membership/me/qr")
    ApiResponse<MemberQrService.QrToken> qr(@AuthenticationPrincipal AuthPrincipal operator) {
        return ApiResponse.ok(qr.generate(operator.userId()));
    }

    @GetMapping("/membership/me")
    ApiResponse<MembershipService.MemberIdentity> identity(@AuthenticationPrincipal AuthPrincipal operator) {
        return ApiResponse.ok(service.identity(operator.userId()));
    }

    @GetMapping("/membership/me/access")
    ApiResponse<MembershipService.AccessView> access(@AuthenticationPrincipal AuthPrincipal operator) {
        return ApiResponse.ok(service.access(operator.userId()));
    }

    @GetMapping("/public/member-verifications/{token}")
    ApiResponse<MemberQrService.Verification> verify(@PathVariable String token) {
        return ApiResponse.ok(qr.verify(token));
    }

    @GetMapping("/admin/membership/applications")
    ApiResponse<List<MembershipService.ApplicationView>> pending(@AuthenticationPrincipal AuthPrincipal operator) {
        return ApiResponse.ok(service.pending(operator.userId()));
    }

    @GetMapping("/admin/membership/applications/history")
    ApiResponse<List<MembershipService.ApplicationView>> history(@AuthenticationPrincipal AuthPrincipal operator,
            @RequestParam(defaultValue = "APPROVED") ApplicationStatus status) {
        return ApiResponse.ok(service.reviewed(operator.userId(), status));
    }

    @GetMapping("/admin/membership/applications/{id}")
    ApiResponse<MembershipService.ApplicationDetail> detail(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID id) {
        return ApiResponse.ok(service.detail(operator.userId(), id));
    }

    @PostMapping("/admin/membership/applications/{id}/approve")
    ApiResponse<Void> approve(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID id,
            @Valid @RequestBody(required = false) ReviewRequest request) {
        service.review(operator.userId(), id, true, request == null ? null : request.comment());
        return ApiResponse.ok(null);
    }

    @PostMapping("/admin/membership/applications/{id}/reject")
    ApiResponse<Void> reject(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID id,
            @Valid @RequestBody(required = false) ReviewRequest request) {
        service.review(operator.userId(), id, false, request == null ? null : request.comment());
        return ApiResponse.ok(null);
    }

    public record ReviewRequest(@Size(max = 500) String comment) {}
}
