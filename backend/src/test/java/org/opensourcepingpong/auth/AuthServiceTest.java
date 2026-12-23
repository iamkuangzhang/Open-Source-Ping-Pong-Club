package org.opensourcepingpong.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.user.domain.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceTest {
  private final UserRepository users = mock(UserRepository.class);
  private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
  private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
  @SuppressWarnings("unchecked")
  private final ValueOperations<String, String> values = mock(ValueOperations.class);
  private final JwtService jwt = mock(JwtService.class);
  private AuthService service;

  @BeforeEach
  void setUp() {
    when(redis.opsForValue()).thenReturn(values);
    when(jwt.issueAccess(any())).thenReturn("access-token");
    service = new AuthService(users, passwordEncoder, redis, jwt, new AuthProperties("x".repeat(64), 15, 30));
  }

  @Test
  void loginAcceptsCorrectPasswordAndRejectsWrongPassword() {
    User user = new User("alice", passwordEncoder.encode("correct-password"));
    user.bindPhone("+8613912345678");
    when(users.findByLoginPhone("+8613912345678")).thenReturn(Optional.of(user));

    assertEquals("access-token", service.login(new AuthDtos.LoginRequest("13912345678", "correct-password")).accessToken());

    var ex = assertThrows(BusinessException.class,
        () -> service.login(new AuthDtos.LoginRequest("13912345678", "wrong-password")));
    assertEquals("AUTH_INVALID_CREDENTIALS", ex.code());
  }

  @Test
  void disabledUserCannotLoginOrRefresh() throws Exception {
    User user = new User("alice", passwordEncoder.encode("correct-password"));
    setStatus(user, UserStatus.DISABLED);
    user.bindEmail("alive@example.invalid");
    when(users.findByLoginEmail("alive@example.invalid")).thenReturn(Optional.of(user));
    when(redis.execute(eq(AuthService.CONSUME_REFRESH), anyList())).thenReturn(user.getId().toString());
    when(users.findById(user.getId())).thenReturn(Optional.of(user));

    assertEquals("AUTH_INVALID_CREDENTIALS", assertThrows(BusinessException.class,
        () -> service.login(new AuthDtos.LoginRequest("alive@example.invalid", "correct-password"))).code());
    assertEquals("AUTH_ACCOUNT_DISABLED", assertThrows(BusinessException.class,
        () -> service.refresh("refresh-token")).code());
  }

  @Test
  void refreshRotatesStoredTokenAndLogoutInvalidatesIt() {
    User user = new User("alice", passwordEncoder.encode("correct-password"));
    UUID userId = user.getId();
    when(redis.execute(eq(AuthService.CONSUME_REFRESH), anyList())).thenReturn(userId.toString());
    when(users.findById(userId)).thenReturn(Optional.of(user));

    var tokens = service.refresh("old-refresh-token");
    service.logout(tokens.refreshToken());

    assertEquals("access-token", tokens.accessToken());
    verify(redis).execute(eq(AuthService.CONSUME_REFRESH), argThat((List<String> keys) -> keys.size()==1 && keys.getFirst().startsWith("auth:refresh:")));
    verify(redis).delete(startsWith("auth:refresh:"));
    verify(values).set(startsWith("auth:refresh:"), eq(userId.toString()), eq(Duration.ofDays(30)));
  }

  @Test
  void malformedCachedRefreshValueIsRejectedAsExpiredToken() {
    when(redis.execute(eq(AuthService.CONSUME_REFRESH), anyList())).thenReturn("not-a-uuid");

    var ex = assertThrows(BusinessException.class, () -> service.refresh("corrupted"));

    assertEquals("AUTH_TOKEN_EXPIRED", ex.code());
    verify(users, never()).findById(any());
  }

  @Test
  void cachedRefreshValueWithoutCredentialVersionIsRejectedAsExpiredToken() {
    User user = new User("alice", passwordEncoder.encode("correct-password"));
    when(redis.execute(eq(AuthService.CONSUME_REFRESH), anyList())).thenReturn(user.getId() + ":" + user.getCredentialVersion());
    when(users.findById(user.getId())).thenReturn(Optional.of(user));

    var ex = assertThrows(BusinessException.class, () -> service.refresh("mismatched"));

    assertEquals("AUTH_TOKEN_EXPIRED", ex.code());
  }

  @Test
  void missingRefreshTokenIsRejected() {
    when(redis.execute(eq(AuthService.CONSUME_REFRESH), anyList())).thenReturn(null);

    var ex = assertThrows(BusinessException.class, () -> service.refresh("missing"));

    assertEquals("AUTH_TOKEN_EXPIRED", ex.code());
  }

  private static void setStatus(User user, UserStatus status) throws Exception {
    Field field = User.class.getDeclaredField("status");
    field.setAccessible(true);
    field.set(user, status);
  }
}
