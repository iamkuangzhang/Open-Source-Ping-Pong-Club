package org.opensourcepingpong.auth;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Duration;
import java.util.*;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.user.domain.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    // Redis 5 remains supported locally. Read and consume within one Redis command.
    static final DefaultRedisScript<String> CONSUME_REFRESH = new DefaultRedisScript<>("""
        local value = redis.call('GET', KEYS[1])
        if value then redis.call('DEL', KEYS[1]) end
        return value
        """, String.class);
    private final UserRepository users; private final PasswordEncoder passwords; private final StringRedisTemplate redis; private final JwtService jwt; private final AuthProperties properties;
    public AuthService(UserRepository users,PasswordEncoder passwords,StringRedisTemplate redis,JwtService jwt,AuthProperties properties){this.users=users;this.passwords=passwords;this.redis=redis;this.jwt=jwt;this.properties=properties;}
    public AuthDtos.TokenResponse login(AuthDtos.LoginRequest request) {
        String entered = request.identifier();
        if (entered==null || entered.isBlank() || request.password().getBytes(StandardCharsets.UTF_8).length>72) throw invalid();
        String address;
        try { address = ContactCodes.address(entered); } catch (BusinessException invalidAddress) { throw invalid(); }
        Optional<User> match = address.contains("@") ? users.findByLoginEmail(address) : users.findByLoginPhone(address);
        User user = match.orElseThrow(AuthService::invalid);
        if (!passwords.matches(request.password(),user.getPasswordHash())) throw invalid();
        if (user.getStatus()!=UserStatus.NORMAL) throw invalid();
        return tokens(user);
    }
    /**
     * Rotates a refresh token. A missing, malformed or already-rotated cache entry
     * is reported as an expired token; the entry is consumed before validation to
     * preserve single-use semantics.
     */
    public AuthDtos.TokenResponse refresh(String token) {
        String value=redis.execute(CONSUME_REFRESH,List.of(refreshKey(token)));
        if(value==null)throw expired();
        String[] fields=value.split(":",2);
        UUID userId;
        try {
            userId = UUID.fromString(fields[0]);
        } catch (IllegalArgumentException malformed) {
            // A corrupted cache entry is an invalid refresh token, never an internal error.
            throw expired();
        }
        User user=users.findById(userId).orElseThrow(AuthService::expired);
        if(user.getStatus()!=UserStatus.NORMAL)throw new BusinessException(HttpStatus.UNAUTHORIZED,"AUTH_ACCOUNT_DISABLED","账号已禁用");
        if(!value.equals(refreshIdentity(user)))throw expired();
        return tokens(user);
    }
    @Transactional public void changePassword(UUID id, AuthDtos.ChangePasswordRequest request) {
        User user = users.findForPasswordChange(id).orElseThrow(AuthService::expired);
        if (user.getStatus() != UserStatus.NORMAL) throw expired();
        if (!passwords.matches(request.currentPassword(), user.getPasswordHash()))
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "CURRENT_PASSWORD_INVALID", "当前密码不正确");
        if (request.currentPassword().equals(request.newPassword()) || request.newPassword().getBytes(StandardCharsets.UTF_8).length > 72)
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "NEW_PASSWORD_INVALID", "请使用与当前密码不同、且 UTF-8 编码不超过 72 字节的新密码");
        user.changePassword(passwords.encode(request.newPassword()));
    }
    private static BusinessException expired() { return new BusinessException(HttpStatus.UNAUTHORIZED,"AUTH_TOKEN_EXPIRED","登录状态已失效"); }
    private static String refreshIdentity(User user) {
        return user.getCredentialVersion()==0?user.getId().toString():user.getId()+":"+user.getCredentialVersion();
    }
    public void logout(String token){redis.delete(refreshKey(token));}
    AuthDtos.TokenResponse tokens(User user){String refresh=randomToken();redis.opsForValue().set(refreshKey(refresh),refreshIdentity(user),Duration.ofDays(properties.refreshTtlDays()));return new AuthDtos.TokenResponse(jwt.issueAccess(new AuthPrincipal(user.getId(),user.getAccount(),user.getCredentialVersion())),refresh,properties.accessTtlMinutes()*60);}
    private static BusinessException invalid(){return new BusinessException(HttpStatus.UNAUTHORIZED,"AUTH_INVALID_CREDENTIALS","登录信息或密码不正确");}
    private static String randomToken(){byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);}
    private static String refreshKey(String token){try{return "auth:refresh:"+Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
