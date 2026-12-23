package org.opensourcepingpong.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
class ContactCodes {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration TTL = Duration.ofMinutes(5);
    private static final DefaultRedisScript<Long> LIMIT = new DefaultRedisScript<>("""
        local n = redis.call('INCR', KEYS[1]); if n == 1 then redis.call('EXPIRE', KEYS[1], 3600) end; return n
        """, Long.class);
    private static final DefaultRedisScript<String> ATTEMPT = new DefaultRedisScript<>("""
        local s = redis.call('GET', KEYS[1]); if not s then return nil end
        local count = tonumber(string.sub(s, 1, 1)); if count <= 0 then return nil end
        local remaining = redis.call('PTTL', KEYS[1]); if remaining <= 0 then return nil end
        redis.call('PSETEX', KEYS[1], remaining, (count-1)..string.sub(s,2)); return string.sub(s,3)
        """, String.class);
    private static final DefaultRedisScript<Long> CONSUME = new DefaultRedisScript<>("""
        local s = redis.call('GET', KEYS[1]); if not s or string.sub(s,3) ~= ARGV[1] then return 0 end
        return redis.call('DEL', KEYS[1])
        """, Long.class);
    private final StringRedisTemplate redis;
    private final PasswordEncoder encoder;
    private final ContactCodeRelay relay;

    ContactCodes(StringRedisTemplate redis, PasswordEncoder encoder, ContactCodeRelay relay) {
        this.redis=redis; this.encoder=encoder; this.relay=relay;
    }

    void reserve(String address, String remote) {
        relay.requireConfigured(address);
        if (atLimit("source:"+remote, 25) || !Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(
            "contact:cooldown:"+digest(address), "1", Duration.ofSeconds(60))) || atLimit("address:"+address, 5)) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "AUTH_CODE_RATE_LIMIT", "发送过于频繁，请稍后再试");
        }
    }

    void send(UUID challenge, String address, String purpose, UUID user) {
        String code = String.format(Locale.ROOT,"%06d",RANDOM.nextInt(1_000_000));
        String key = key(challenge,address,purpose,user);
        redis.opsForValue().set(key, "5:"+encoder.encode(code), TTL);
        try { relay.send(address.contains("@") ? "email" : "sms",address,code,purpose.split(":",2)[0]); }
        catch (BusinessException unavailable) { redis.delete(key); throw unavailable; }
    }

    void verify(UUID challenge, String address, String purpose, UUID user, String code) {
        String key = key(challenge,address,purpose,user);
        String hash = redis.execute(ATTEMPT, List.of(key));
        if (hash == null || !encoder.matches(code,hash) || !Long.valueOf(1).equals(redis.execute(CONSUME,List.of(key),hash))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,"AUTH_CODE_INVALID","验证码错误或已失效");
        }
    }

    static String phone(String raw) {
        String value = raw.strip();
        if (value.startsWith("+86")) value=value.substring(3);
        if (!value.matches("1[3-9][0-9]{9}")) throw invalidContact();
        return "+86"+value;
    }

    static String address(String raw) {
        String value = raw.strip().toLowerCase(Locale.ROOT);
        if (!value.contains("@")) return phone(value);
        if (!value.matches("[a-z0-9.!#$%&'*+/=?^_`{|}~-]{1,64}@[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+")) throw invalidContact();
        return value;
    }

    private boolean atLimit(String key, long max) {
        Long total=redis.execute(LIMIT,List.of("contact:limit:"+digest(key)));
        return total==null || total>max;
    }
    private static String key(UUID challenge,String address,String purpose,UUID user) {
        return "contact:code:"+challenge+":"+digest(purpose+":"+user+":"+address);
    }
    private static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static BusinessException invalidContact() {
        return new BusinessException(HttpStatus.BAD_REQUEST,"AUTH_CONTACT_INVALID","请输入有效的中国大陆手机号或邮箱");
    }
}
