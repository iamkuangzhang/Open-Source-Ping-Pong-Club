package org.opensourcepingpong.organization;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class OrganizationController {
    private final OrganizationService service;

    public OrganizationController(OrganizationService service) { this.service = service; }

    @GetMapping("/organization/roles")
    ApiResponse<List<OrganizationService.RoleView>> roles() { return ApiResponse.ok(service.roles()); }

    @GetMapping("/admin/members")
    ApiResponse<OrganizationService.MemberPage> members(@AuthenticationPrincipal AuthPrincipal operator,
            @RequestParam(defaultValue = "") String query, @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "false") boolean inactive) {
        return ApiResponse.ok(service.members(operator.userId(), query, page, inactive));
    }

    @GetMapping("/members/{userId}/roles")
    ApiResponse<List<RoleCode>> memberRoles(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID userId) {
        return ApiResponse.ok(service.memberRoles(operator.userId(), userId));
    }

    @PutMapping("/admin/members/{userId}/roles")
    ApiResponse<List<RoleCode>> updateRoles(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID userId,
            @Valid @RequestBody OrganizationService.UpdateRoles request) {
        return ApiResponse.ok(service.updateRoles(operator.userId(), userId, request));
    }

    @GetMapping("/admin/members/{userId}/role-options")
    ApiResponse<OrganizationService.RoleEditor> roleOptions(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID userId) {
        return ApiResponse.ok(service.roleEditor(operator.userId(), userId));
    }

    @PostMapping("/admin/members/{userId}/remove")
    ApiResponse<Void> removeMember(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID userId,
            @Valid @RequestBody OrganizationService.RemoveMember request) {
        service.removeMember(operator.userId(), userId, request);
        return ApiResponse.ok(null);
    }

    @PostMapping("/admin/members/{userId}/restore")
    ApiResponse<Void> restoreMember(@AuthenticationPrincipal AuthPrincipal operator,@PathVariable UUID userId,
            @Valid @RequestBody OrganizationService.RemoveMember request) {
        service.restoreMember(operator.userId(),userId,request);
        return ApiResponse.ok(null);
    }
}
