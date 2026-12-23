package org.opensourcepingpong.user;

import jakarta.validation.Valid;
import java.io.IOException;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
class UserAvatarController {
    private final UserService service;

    UserAvatarController(UserService service) { this.service = service; }

    @PostMapping(value = "/users/me/with-avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<UserService.UserView> update(@AuthenticationPrincipal AuthPrincipal principal,
            @Valid @ModelAttribute UserService.UpdateProfileRequest profile,
            @RequestParam("file") MultipartFile file) throws IOException {
        return ApiResponse.ok(service.updateWithAvatar(principal.userId(), profile, file));
    }

    @GetMapping("/public/avatars/{id}")
    ResponseEntity<byte[]> image(@PathVariable UUID id) {
        var avatar = service.publicAvatar(id);
        if (avatar == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(avatar.mediaType()))
            .header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noStore()).body(avatar.content());
    }
}
