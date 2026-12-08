package org.opensourcepingpong.auth;
import java.util.UUID;
public record AuthPrincipal(UUID userId, String account, long credentialVersion) {
    public AuthPrincipal(UUID userId, String account) { this(userId, account, 0); }
}
