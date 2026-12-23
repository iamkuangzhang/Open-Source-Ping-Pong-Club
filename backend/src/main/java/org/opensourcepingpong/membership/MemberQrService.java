package org.opensourcepingpong.membership;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.OrganizationMemberIdentity;
import org.opensourcepingpong.organization.OrganizationScope;
import org.opensourcepingpong.organization.RoleCode;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class MemberQrService {
    private final MembershipRepository memberships; private final StringRedisTemplate redis; private final AuthorizationService roles; private final MembershipApplicationRepository applications;
    private final JdbcTemplate jdbc;
    public MemberQrService(MembershipRepository memberships, StringRedisTemplate redis, AuthorizationService roles,
            MembershipApplicationRepository applications, JdbcTemplate jdbc) {
        this.memberships=memberships; this.redis=redis; this.roles=roles; this.applications=applications; this.jdbc=jdbc;
    }
    public QrToken generate(UUID user) {
        var scope=OrganizationScope.current();
        String identity;
        if(scope.legacy()) identity=user+"|"+active(user).getUpdatedAt();
        else {
            var member=OrganizationMemberIdentity.find(jdbc,scope.id(),user);
            if(member==null) throw expired();
            identity="org|"+scope.id()+"|"+user+"|"+member.joinedAt();
        }
        byte[] bytes=new byte[32]; new SecureRandom().nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redis.opsForValue().set(key(token),identity,Duration.ofSeconds(60));
        return new QrToken(token,60);
    }
    /**
     * Verifies a short-lived QR token against the cached identity and the member's
     * current state. Any unusable or malformed cache value is reported as an expired
     * token, so no unchecked exception escapes this public endpoint.
     */
    public Verification verify(String token) {
        String userId = redis.opsForValue().get(key(token));
        if (userId == null) throw new BusinessException(HttpStatus.NOT_FOUND,"QR_TOKEN_EXPIRED","二维码已过期");
        var scope=OrganizationScope.current();
        if (!scope.legacy()) {
            String[] values=userId.split("\\|",4);
            if(values.length!=4 || !"org".equals(values[0]) || !scope.id().toString().equals(values[1])) throw expired();
            UUID memberId;
            try { memberId=UUID.fromString(values[2]); } catch(IllegalArgumentException e) { throw expired(); }
            var member=OrganizationMemberIdentity.find(jdbc,scope.id(),memberId);
            if(member==null || !member.joinedAt().equals(values[3])) throw expired();
            return new Verification(member.verifiedName(),member.memberNumber(),member.role(),"ACTIVE",Instant.now(),
                member.organizationName(),member.nickname());
        }
        String[] identity = userId.split("\\|",2);
        UUID id;
        try {
            id = UUID.fromString(identity[0]);
        } catch (IllegalArgumentException malformed) {
            throw expired();
        }
        Membership member = active(id);
        if (identity.length != 2 || !member.getUpdatedAt().toString().equals(identity[1])) {
            throw expired();
        }
        String name = applications.findFirstByUserIdAndStatusOrderByCreatedAtDescIdDesc(id, ApplicationStatus.APPROVED)
            .map(MembershipApplication::getRealName).map(String::strip).filter(value -> !value.isBlank()).orElse(null);
        var jobs = roles.roles(id);
        String role = java.util.stream.Stream.of(RoleCode.ADVISOR, RoleCode.PRESIDENT, RoleCode.VICE_PRESIDENT, RoleCode.MINISTER, RoleCode.VICE_MINISTER)
            .filter(jobs::contains).findFirst().orElse(RoleCode.MEMBER).name();
        return new Verification(name, member.getMemberNumber(), role, member.getStatus().name(), Instant.now(), null, null);
    }
    private Membership active(UUID id) { Membership m=memberships.findByUserId(id).orElseThrow(()->new BusinessException(HttpStatus.FORBIDDEN,"QR_TOKEN_INVALID","不是正式成员")); if(m.getStatus()!=MembershipStatus.ACTIVE) throw new BusinessException(HttpStatus.FORBIDDEN,"QR_TOKEN_INVALID","成员状态无效"); return m; }
    private static BusinessException expired() { return new BusinessException(HttpStatus.NOT_FOUND,"QR_TOKEN_EXPIRED","请出示新的成员身份码"); }
    private static String key(String token) { try{return "member:qr:"+Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);} }
    public record QrToken(String token,long expiresIn) {}
    public record Verification(String name,String memberNumber,String role,String status,Instant verifiedAt,
        String organizationName,String nickname) {}
}
