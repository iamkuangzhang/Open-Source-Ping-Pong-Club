package org.opensourcepingpong.user;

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

class UserAvatarControllerTest {
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final UUID userId = UUID.randomUUID();
  private final AuthPrincipal principal = new AuthPrincipal(userId, "player");
  private UserAvatarController controller;

  @BeforeEach
  void setUp() {
    controller = new UserAvatarController(jdbc);
  }

  @Test
  void uploadStoresImageAndUpdatesProfileUrl() throws Exception {
    var file = new MockMultipartFile("file", "avatar.png", "image/png", new byte[]{1, 2, 3});
    when(jdbc.update(startsWith("insert into user_avatar_files"), eq(userId), eq("image/png"), any(byte[].class))).thenReturn(1);
    when(jdbc.update(startsWith("update user_profiles set avatar_url"), anyString(), eq(userId))).thenReturn(1);

    var result = controller.upload(principal, file);

    assertTrue(result.data().get("avatarUrl").startsWith("/api/v1/users/" + userId + "/avatar?v="));
    verify(jdbc).update(startsWith("insert into user_avatar_files"), eq(userId), eq("image/png"), any(byte[].class));
    verify(jdbc).update(startsWith("update user_profiles set avatar_url"), anyString(), eq(userId));
  }

  @Test
  void uploadRejectsUnsupportedType() {
    var file = new MockMultipartFile("file", "avatar.gif", "image/gif", new byte[]{1});

    var error = assertThrows(BusinessException.class, () -> controller.upload(principal, file));

    assertEquals("AVATAR_TYPE_NOT_SUPPORTED", error.code());
    verify(jdbc, never()).update(startsWith("insert into user_avatar_files"), any(), any(), any());
  }

  @Test
  void uploadRejectsFilesLargerThanTwoMegabytes() {
    var file = new MockMultipartFile("file", "avatar.png", "image/png", new byte[2 * 1024 * 1024 + 1]);

    var error = assertThrows(BusinessException.class, () -> controller.upload(principal, file));

    assertEquals("AVATAR_TOO_LARGE", error.code());
  }

  @Test
  void avatarIsServedAsStoredImageBytes() {
    UUID owner = UUID.randomUUID();
    when(jdbc.queryForList(startsWith("select content_type,bytes"), eq(owner)))
        .thenReturn(List.of(Map.of("content_type", "image/png", "bytes", new byte[]{4, 5, 6})));

    var response = controller.avatar(owner);

    assertArrayEquals(new byte[]{4, 5, 6}, response.getBody());
    assertEquals("image/png", response.getHeaders().getContentType().toString());
  }

  @Test
  void missingAvatarReturnsNotFound() {
    UUID owner = UUID.randomUUID();
    when(jdbc.queryForList(startsWith("select content_type,bytes"), eq(owner))).thenReturn(List.of());

    var error = assertThrows(BusinessException.class, () -> controller.avatar(owner));

    assertEquals("AVATAR_NOT_FOUND", error.code());
  }
}
