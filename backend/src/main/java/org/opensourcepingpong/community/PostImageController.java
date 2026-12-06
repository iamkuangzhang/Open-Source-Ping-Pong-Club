package org.opensourcepingpong.community;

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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class PostImageController {
  private static final long MAX_BYTES = 2 * 1024 * 1024;
  private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

  private final JdbcTemplate jdbc;

  public PostImageController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @PostMapping("/images")
  ApiResponse<Map<String, String>> upload(@AuthenticationPrincipal AuthPrincipal principal,
      @RequestParam("file") MultipartFile file) throws IOException {
    String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
    if (file.isEmpty() || !ALLOWED_TYPES.contains(contentType)) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMAGE_TYPE_NOT_SUPPORTED", "仅支持 JPG、PNG 或 WebP 图片");
    }
    if (file.getSize() > MAX_BYTES) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "IMAGE_TOO_LARGE", "图片不能超过 2MB");
    }
    UUID id = UUID.randomUUID();
    jdbc.update("insert into post_image_files(id,uploader_user_id,content_type,bytes) values(?,?,?,?)",
        id, principal.userId(), contentType, file.getBytes());
    return ApiResponse.ok(Map.of("imageUrl", "/api/v1/public/images/" + id));
  }

  @GetMapping("/public/images/{id}")
  ResponseEntity<byte[]> image(@PathVariable UUID id) {
    var rows = jdbc.queryForList("select content_type,bytes from post_image_files where id=?", id);
    if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "image not found");
    var row = rows.getFirst();
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(String.valueOf(row.get("content_type"))))
        .cacheControl(CacheControl.noCache())
        .body((byte[]) row.get("bytes"));
  }
}
