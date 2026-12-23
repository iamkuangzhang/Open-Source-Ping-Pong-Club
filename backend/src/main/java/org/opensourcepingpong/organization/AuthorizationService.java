package org.opensourcepingpong.organization;
import java.util.*; import org.opensourcepingpong.common.api.BusinessException; import org.springframework.http.HttpStatus; import org.springframework.stereotype.Service;
@Service
public class AuthorizationService {
    private static final Set<RoleCode> MANAGERS = EnumSet.of(RoleCode.VICE_MINISTER, RoleCode.MINISTER,
        RoleCode.VICE_PRESIDENT, RoleCode.PRESIDENT, RoleCode.ADVISOR);
    private final UserOrganizationRoleRepository roles;

    public AuthorizationService(UserOrganizationRoleRepository roles) { this.roles = roles; }
    public Set<RoleCode> roles(UUID user) { return roles.activeCodes(user); }

    public boolean allows(UUID user, Permission permission) {
        var scope = OrganizationScope.current();
        if (!scope.legacy()) return scope.managesCompetitions() && switch (permission) {
            case COMPETITION_CREATE, COMPETITION_MANAGE, MATCH_SCORE_EDIT, COMPETITION_FINALIZE,
                ANNOUNCEMENT_MANAGE, FORUM_MODERATE, MEMBERSHIP_REVIEW -> true;
            default -> false;
        };
        return allows(roles(user), permission);
    }

    public Set<Permission> permissions(Set<RoleCode> codes) {
        var result = EnumSet.noneOf(Permission.class);
        for (Permission permission : Permission.values()) {
            if (allows(codes, permission)) result.add(permission);
        }
        return result;
    }

    private boolean allows(Set<RoleCode> codes, Permission permission) {
        return switch (permission) {
            case ROLE_MANAGE -> !Collections.disjoint(codes, MANAGERS);
            default -> !Collections.disjoint(codes, MANAGERS);
        };
    }

    public void require(UUID user, Permission permission) {
        if (!allows(user, permission)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "无权执行该操作");
        }
    }
}
