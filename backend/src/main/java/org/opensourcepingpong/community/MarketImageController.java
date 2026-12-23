package org.opensourcepingpong.community;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.common.media.ImageTypes;
import org.opensourcepingpong.organization.OrganizationScope;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
class MarketImageController {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final JdbcTemplate jdbc;

    MarketImageController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    @PostMapping(value = "/files/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ApiResponse<Map<String, UUID>> upload(@AuthenticationPrincipal AuthPrincipal owner, @RequestParam("file") MultipartFile file) throws IOException {
        if (file.getSize() < 12 || file.getSize() > MAX_BYTES) throw invalidImage();
        byte[] bytes = file.getBytes();
        String media = imageType(bytes);
        if (media == null || !media.equals(file.getContentType())) throw invalidImage();
        UUID org = OrganizationScope.current().id();
        jdbc.queryForList("select id from users where id=? for update", owner.userId());
        jdbc.update("""
            delete from market_images i where owner_user_id=? and organization_id=? and created_at<now()-interval '1 day'
              and not exists(select 1 from community_posts p where p.market_image_id=i.id)
            """, owner.userId(),org);
        Integer pending = jdbc.queryForObject("""
            select count(*) from market_images i where owner_user_id=? and organization_id=?
              and not exists(select 1 from community_posts p where p.market_image_id=i.id)
            """, Integer.class, owner.userId(),org);
        if (pending != null && pending >= 6) throw new BusinessException(HttpStatus.CONFLICT, "IMAGE_UPLOAD_LIMIT", "有多张图片尚未发布，请稍后再上传");
        UUID id = UUID.randomUUID();
        jdbc.update("insert into market_images(id,owner_user_id,media_type,content,organization_id) values (?,?,?,?,?)", id, owner.userId(), media, bytes,org);
        return ApiResponse.ok(Map.of("id", id));
    }

    @GetMapping("/public/market-images/{id}")
    ResponseEntity<byte[]> image(@PathVariable UUID id) {
        return jdbc.query("""
            select i.media_type,i.content from market_images i join community_posts p on p.market_image_id=i.id
            where i.id=? and i.organization_id=? and p.organization_id=i.organization_id
              and p.post_type='MARKETPLACE' and p.visibility='PUBLIC'
              and p.status in ('ON_SALE','PUBLISHED','SOLD') and (p.expires_at is null or p.expires_at>now())
            """, (rs, row) -> ResponseEntity.ok().contentType(MediaType.parseMediaType(rs.getString("media_type")))
                .header("X-Content-Type-Options", "nosniff").cacheControl(CacheControl.noStore()).body(rs.getBytes("content")), id,OrganizationScope.current().id())
            .stream().findFirst().orElseGet(() -> ResponseEntity.notFound().build());
    }

    static String imageType(byte[] b) {
        return ImageTypes.detect(b);
    }

    private static BusinessException invalidImage() {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_IMAGE", "请选择不超过 4 MB 的 JPG、PNG 或 WebP 图片");
    }
}
