package org.opensourcepingpong.organization;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/organizations")
class OrgDirectoryController {
    private final OrgDirectoryService directory;
    OrgDirectoryController(OrgDirectoryService directory) { this.directory = directory; }

    enum Kind { SCHOOL, COMPANY, CLUB, OTHER }
    enum Appointment { ADMIN, MEMBER }
    record Profile(@NotBlank @Size(max=80) String name, @NotNull Kind kind,
                   @Size(max=80) String region, @Size(max=500) String description,
                   @Pattern(regexp="[a-zA-Z0-9_-]{16,80}") String creationKey) {
        @AssertTrue(message="组织名称至少需要两个字")
        public boolean isNameLengthValid() { return name == null || name.strip().length() >= 2; }
    }
    record Application(@NotBlank @Size(max=40) String realName, @Size(max=500) String reason) {}
    record Decision(@NotNull Boolean approve) {}
    record RoleChange(@NotNull Appointment role) {}
    record Nomination(@NotNull UUID userId) {}
    record SearchPage(List<Map<String,Object>> items, boolean hasMore) {}

    @GetMapping
    ApiResponse<SearchPage> search(@AuthenticationPrincipal AuthPrincipal user,
        @RequestParam(defaultValue="") @Size(max=80) String q, @RequestParam(defaultValue="1") @Min(1) @Max(10000) int page) {
        var rows = directory.search(user.userId(),q,page);
        return ApiResponse.ok(new SearchPage(rows.stream().limit(20).toList(),rows.size()>20));
    }
    @GetMapping("/mine")
    ApiResponse<List<Map<String,Object>>> mine(@AuthenticationPrincipal AuthPrincipal user) {
        return ApiResponse.ok(directory.mine(user.userId()));
    }
    @GetMapping("/regions")
    ApiResponse<List<OrganizationRegions.Province>> regions() {
        return ApiResponse.ok(directory.provinces());
    }
    @GetMapping("/{org}")
    ApiResponse<Map<String,Object>> detail(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org) {
        return ApiResponse.ok(directory.detail(user.userId(),org));
    }
    @PostMapping
    ApiResponse<Map<String,UUID>> create(@AuthenticationPrincipal AuthPrincipal user,@Valid @RequestBody Profile data) {
        return ApiResponse.ok(Map.of("id",directory.create(user.userId(),data)));
    }
    @PutMapping("/{org}")
    ApiResponse<Void> edit(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org,@Valid @RequestBody Profile data) {
        directory.edit(user.userId(),org,data);
        return ApiResponse.ok(null);
    }
    @PostMapping("/{org}/applications")
    ApiResponse<Map<String,UUID>> apply(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org,@Valid @RequestBody Application data) {
        return ApiResponse.ok(Map.of("id",directory.apply(user.userId(),org,data.realName(),data.reason())));
    }
    @GetMapping("/{org}/applications")
    ApiResponse<List<Map<String,Object>>> requests(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org) {
        return ApiResponse.ok(directory.requests(user.userId(),org));
    }
    @PostMapping("/{org}/applications/{request}/decision")
    ApiResponse<Void> review(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org,@PathVariable UUID request,@Valid @RequestBody Decision data) {
        directory.review(user.userId(),org,request,data.approve());
        return ApiResponse.ok(null);
    }
    @PostMapping("/{org}/applications/{request}/withdraw")
    ApiResponse<Void> withdrawApplication(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org,@PathVariable UUID request) {
        directory.withdrawApplication(user.userId(),org,request);
        return ApiResponse.ok(null);
    }
    @GetMapping("/{org}/members")
    ApiResponse<List<Map<String,Object>>> members(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org) {
        return ApiResponse.ok(directory.members(user.userId(),org));
    }
    @PutMapping("/{org}/members/{target}/role")
    ApiResponse<Void> appoint(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org,@PathVariable UUID target,@Valid @RequestBody RoleChange data) {
        directory.changeRole(user.userId(),org,target,data.role());
        return ApiResponse.ok(null);
    }
    @DeleteMapping("/{org}/members/me")
    ApiResponse<Void> leave(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org) {
        directory.leave(user.userId(),org);
        return ApiResponse.ok(null);
    }
    @DeleteMapping("/{org}/members/{target}")
    ApiResponse<Void> remove(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org,@PathVariable UUID target) {
        directory.remove(user.userId(),org,target);
        return ApiResponse.ok(null);
    }
    @GetMapping("/{org}/transfer")
    ApiResponse<Map<String,Object>> transfer(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org) {
        return ApiResponse.ok(directory.transfer(user.userId(),org));
    }
    @PostMapping("/{org}/transfer")
    ApiResponse<Void> nominate(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org,@Valid @RequestBody Nomination data) {
        directory.nominate(user.userId(),org,data.userId());
        return ApiResponse.ok(null);
    }
    @DeleteMapping("/{org}/transfer")
    ApiResponse<Void> withdraw(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org) {
        directory.withdraw(user.userId(),org);
        return ApiResponse.ok(null);
    }
    @PostMapping("/{org}/transfer/accept")
    ApiResponse<Void> accept(@AuthenticationPrincipal AuthPrincipal user,@PathVariable UUID org) {
        directory.accept(user.userId(),org);
        return ApiResponse.ok(null);
    }
}
