package org.opensourcepingpong.user;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/users")
public class UserAvatarController {
  private static final long MAX_BYTES = 2 * 1024 * 1024;
  private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

  private final JdbcTemplate jdbc;

  public UserAvatarController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @PostMapping("/me/avatar")
  @Transactional
  ApiResponse<Map<String, String>> upload(@AuthenticationPrincipal AuthPrincipal principal,
      @RequestParam("file") MultipartFile file) throws IOException {
    String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
    if (file.isEmpty() || !ALLOWED_TYPES.contains(contentType)) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "AVATAR_TYPE_NOT_SUPPORTED", "仅支持 JPG、PNG 或 WebP 图片");
    }
    if (file.getSize() > MAX_BYTES) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "AVATAR_TOO_LARGE", "头像文件不能超过 2MB");
    }
    jdbc.update("""
        insert into user_avatar_files(user_id,content_type,bytes,updated_at)
        values(?,?,?,current_timestamp)
        on conflict(user_id) do update
        set content_type=excluded.content_type,bytes=excluded.bytes,updated_at=current_timestamp
        """, principal.userId(), contentType, file.getBytes());
    String avatarUrl = "/api/v1/users/" + principal.userId() + "/avatar?v=" + System.currentTimeMillis();
    jdbc.update("update user_profiles set avatar_url=?,updated_at=current_timestamp where user_id=?", avatarUrl, principal.userId());
    return ApiResponse.ok(Map.of("avatarUrl", avatarUrl));
  }

  @GetMapping("/{id}/avatar")
  ResponseEntity<byte[]> avatar(@PathVariable UUID id) {
    var rows = jdbc.queryForList("select content_type,bytes from user_avatar_files where user_id=?", id);
    if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "AVATAR_NOT_FOUND", "avatar not found");
    var row = rows.getFirst();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(String.valueOf(row.get("content_type"))))
        .cacheControl(CacheControl.noCache())
        .body((byte[]) row.get("bytes"));
  }
}
