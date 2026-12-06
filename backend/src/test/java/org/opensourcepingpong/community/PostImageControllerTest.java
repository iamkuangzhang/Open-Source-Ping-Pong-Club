package org.opensourcepingpong.community;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

class PostImageControllerTest {
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final UUID userId = UUID.randomUUID();
  private final AuthPrincipal principal = new AuthPrincipal(userId, "player");
  private PostImageController controller;

  @BeforeEach
  void setUp() {
    controller = new PostImageController(jdbc);
  }

  @Test
  void uploadStoresImageAndReturnsPublicUrl() throws Exception {
    var file = new MockMultipartFile("file", "paddle.png", "image/png", new byte[]{1, 2, 3});

    var result = controller.upload(principal, file);

    assertTrue(result.data().get("imageUrl").startsWith("/api/v1/public/images/"));
    verify(jdbc).update(startsWith("insert into post_image_files"), any(UUID.class), eq(userId), eq("image/png"), any(byte[].class));
  }

  @Test
  void uploadRejectsUnsupportedTypeAndOversizedImage() {
    var gif = new MockMultipartFile("file", "paddle.gif", "image/gif", new byte[]{1});
    assertEquals("IMAGE_TYPE_NOT_SUPPORTED",
        assertThrows(BusinessException.class, () -> controller.upload(principal, gif)).code());

    var oversized = new MockMultipartFile("file", "paddle.jpg", "image/jpeg", new byte[2 * 1024 * 1024 + 1]);
    assertEquals("IMAGE_TOO_LARGE",
        assertThrows(BusinessException.class, () -> controller.upload(principal, oversized)).code());
    verify(jdbc, never()).update(startsWith("insert into post_image_files"), any(), any(), any(), any());
  }

  @Test
  void imageIsServedFromStoredBytes() {
    UUID id = UUID.randomUUID();
    when(jdbc.queryForList(startsWith("select content_type,bytes"), eq(id)))
        .thenReturn(List.of(Map.of("content_type", "image/jpeg", "bytes", new byte[]{7, 8})));

    var response = controller.image(id);

    assertArrayEquals(new byte[]{7, 8}, response.getBody());
    assertEquals("image/jpeg", response.getHeaders().getContentType().toString());
  }

  @Test
  void missingImageReturnsNotFound() {
    UUID id = UUID.randomUUID();
    when(jdbc.queryForList(startsWith("select content_type,bytes"), eq(id))).thenReturn(List.of());

    assertEquals("IMAGE_NOT_FOUND", assertThrows(BusinessException.class, () -> controller.image(id)).code());
  }
}
