package org.opensourcepingpong.organization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.SQLException;
import java.util.*;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationService {
    private static final int PAGE_SIZE = 30;
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private final ObjectMapper json;

    public OrganizationService(JdbcTemplate jdbc, AuthorizationService auth, ObjectMapper json) {
        this.jdbc = jdbc;
        this.auth = auth;
        this.json = json;
    }

    public List<RoleView> roles() {
        return jdbc.query("select code,name from organization_roles", (rs, row) -> {
            RoleCode code = RoleCode.valueOf(rs.getString("code"));
            return new RoleView(code, rs.getString("name"), true);
        }).stream().sorted(Comparator.comparing(RoleView::code)).toList();
    }

    public MemberPage members(UUID operator, String query, int page) {
        return members(operator,query,page,false);
    }

    public MemberPage members(UUID operator, String query, int page, boolean inactive) {
        auth.require(operator, Permission.MEMBERSHIP_REVIEW);
        if (inactive) requireRestoreAccess(operator);
        RoleCode actor = primaryRole(operator);
        if (page < 1 || query.length() > 80) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "搜索词或页码无效");
        }
        String term = query.strip();
        var items = jdbc.query("""
            select m.user_id, m.member_number, m.status, p.nickname, coalesce(a.real_name, p.nickname) as display_name,
                   array(select r.code from user_organization_roles ur join organization_roles r on r.id=ur.role_id
                         where ur.user_id=m.user_id and ur.revoked_at is null order by r.code) as roles
            from memberships m join users u on u.id=m.user_id join user_profiles p on p.user_id=m.user_id
            left join lateral (select real_name from membership_applications
                where user_id=m.user_id and status='APPROVED' order by reviewed_at desc nulls last, id limit 1) a on true
            where (case when ? then m.status in ('LEFT','REMOVED') else m.status='ACTIVE' end) and u.status='NORMAL'
                and (strpos(lower(m.member_number),lower(?))>0 or strpos(lower(p.nickname),lower(?))>0
                     or strpos(lower(coalesce(a.real_name,p.nickname)),lower(?))>0)
            order by m.joined_at desc, m.user_id limit ? offset ?
            """, (rs, row) -> new MemberView(rs.getObject("user_id", UUID.class), rs.getString("member_number"),
                rs.getString("display_name"), rs.getString("nickname"), roleArray(rs.getArray("roles")), rs.getString("status"), false),
            inactive, term, term, term, PAGE_SIZE + 1, (page - 1L) * PAGE_SIZE);
        var visible = items.stream().limit(PAGE_SIZE).map(item -> new MemberView(item.userId(), item.memberNumber(),
            item.displayName(), item.nickname(), item.roles(), item.status(), !inactive && canEdit(actor, primaryRole(item.roles())))).toList();
        return new MemberPage(visible, page, items.size() > PAGE_SIZE,
            auth.allows(operator, Permission.ROLE_MANAGE), canRestore(operator));
    }

    @Transactional
    public void restoreMember(UUID operator, UUID member, RemoveMember request) {
        lockRoleChanges();
        requireRestoreAccess(operator);
        var rows = jdbc.queryForList("""
            select m.id,m.status from memberships m join users u on u.id=m.user_id
            where m.user_id=? and u.status='NORMAL' for update of m,u
            """, member);
        if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND,"MEMBER_NOT_FOUND","没有可恢复的成员记录");
        var row=rows.getFirst();
        if (!Set.of("LEFT","REMOVED").contains(row.get("status"))) throw new BusinessException(HttpStatus.CONFLICT,"MEMBER_ALREADY_ACTIVE","成员资格已是有效状态");
        if (auth.roles(member).stream().anyMatch(role->role!=RoleCode.MEMBER))
            throw new BusinessException(HttpStatus.CONFLICT,"MEMBER_RESTORE_PROTECTED","请先核对历史职务，不能自动恢复管理权限");
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from rating_accounts where user_id=? and organization_id=?)",Boolean.class,member,OrganizationScope.LEGACY_ID)))
            throw new BusinessException(HttpStatus.CONFLICT,"RATING_ACCOUNT_NOT_FOUND","历史积分账户缺失，不能自动创建新账户");
        jdbc.update("update memberships set status='ACTIVE',left_at=null,updated_at=now() where id=?",row.get("id"));
        jdbc.update("""
            insert into user_organization_roles(id,user_id,role_id,granted_by,granted_at)
            select ?,?,id,?,now() from organization_roles where code='MEMBER'
            on conflict (user_id,role_id) do update set granted_by=excluded.granted_by,granted_at=now(),revoked_by=null,revoked_at=null
            """,UUID.randomUUID(),member,operator);
        jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id,before_json,after_json,reason)
            values (?,?,'MEMBER_RESTORED','USER',?,jsonb_build_object('status',cast(? as text)),jsonb_build_object('status','ACTIVE'),?)
            """,UUID.randomUUID(),operator,member,row.get("status"),request.reason().strip());
        jdbc.update("""
            insert into notifications(id,user_id,notification_type,title,content)
            values (?,?,'MEMBER_RESTORED','正式成员资格已恢复','原积分与历史记录不变，可重新查看成员身份码。')
            """,UUID.randomUUID(),member);
    }

    private static List<RoleCode> roleArray(java.sql.Array array) throws SQLException {
        try {
            return Arrays.stream((String[]) array.getArray()).map(RoleCode::valueOf).sorted().toList();
        } finally {
            array.free();
        }
    }

    public List<RoleCode> memberRoles(UUID operator, UUID member) {
        if (!operator.equals(member)) auth.require(operator, Permission.MEMBERSHIP_REVIEW);
        requireActive(member, false);
        return ordered(auth.roles(member));
    }

    @Transactional
    public void removeMember(UUID operator, UUID member, RemoveMember request) {
        lockRoleChanges();
        auth.require(operator, Permission.MEMBER_REMOVE);
        var rows = jdbc.queryForList("select id,status from memberships where user_id=? for update", member);
        if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "ACTIVE_MEMBER_NOT_FOUND", "未找到正式成员");
        var row = rows.getFirst();
        if (!"ACTIVE".equals(row.get("status"))) {
            throw new BusinessException(HttpStatus.CONFLICT, "MEMBER_NOT_ACTIVE", "该成员已经失效，请刷新名单");
        }
        if (operator.equals(member) || !auth.roles(member).equals(Set.of(RoleCode.MEMBER))) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "MEMBER_REMOVE_PROTECTED", "仅可移除未担任职务的正式成员");
        }
        jdbc.update("update memberships set status='REMOVED',left_at=now(),updated_at=now() where id=?", row.get("id"));
        jdbc.update("""
            update user_organization_roles set revoked_by=?,revoked_at=now()
            where user_id=? and role_id=(select id from organization_roles where code='MEMBER') and revoked_at is null
            """, operator, member);
        jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id,before_json,after_json,reason)
            values(?,?,'MEMBER_REMOVED','USER',?,jsonb_build_object('status','ACTIVE'),jsonb_build_object('status','REMOVED'),?)
            """, UUID.randomUUID(), operator, member, request.reason().strip());
        jdbc.update("""
            insert into notifications(id,user_id,notification_type,title,content)
            values(?,?,'MEMBER_REMOVED','正式成员资格已结束','账号及历史比赛和积分记录仍保留。如有疑问，请联系开源乓协管理人员。')
            """, UUID.randomUUID(), member);
    }

    public RoleEditor roleEditor(UUID operator, UUID member) {
        auth.require(operator, Permission.ROLE_MANAGE);
        requireActive(member, false);
        return new RoleEditor(ordered(auth.roles(member)), assignableRoles(primaryRole(operator), primaryRole(member)));
    }

    @Transactional
    public List<RoleCode> updateRoles(UUID operator, UUID member, UpdateRoles request) {
        lockRoleChanges();
        auth.require(operator, Permission.ROLE_MANAGE);
        RoleCode desired = parseRole(request.roles().getFirst());
        RoleCode expected = parseRole(request.expectedRoles().getFirst());
        requireActive(member, true);
        RoleCode current = primaryRole(member);
        RoleCode actor = primaryRole(operator);
        if (!canEdit(actor, current)) throw roleDenied();
        if (current != expected) {
            throw new BusinessException(HttpStatus.CONFLICT, "MEMBER_ROLE_CONFLICT", "职务已被其他人更新，请重新加载");
        }
        if (!assignableRoles(actor, current).contains(desired)) throw roleDenied();
        if (current == desired) return List.of(current);

        if (desired == RoleCode.PRESIDENT || desired == RoleCode.ADVISOR) {
            var incumbents = jdbc.queryForList("""
                select ur.user_id from user_organization_roles ur join organization_roles r on r.id=ur.role_id
                where r.code=? and ur.revoked_at is null and ur.user_id<>?
                """, UUID.class, desired.name(), member);
            for (UUID incumbent : incumbents) {
                replaceRole(operator, incumbent, desired, RoleCode.VICE_PRESIDENT, request.reason().strip());
            }
        }
        replaceRole(operator, member, current, desired, request.reason().strip());
        return List.of(desired);
    }

    private void replaceRole(UUID operator, UUID member, RoleCode before, RoleCode after, String reason) {
        jdbc.update("""
            update user_organization_roles set revoked_by=?,revoked_at=current_timestamp
            where user_id=? and revoked_at is null
            """, operator, member);
        int granted = jdbc.update("""
            insert into user_organization_roles(id,user_id,role_id,granted_by,granted_at)
            select ?,?,id,?,current_timestamp from organization_roles where code=?
            on conflict (user_id,role_id) do update set granted_by=excluded.granted_by,
                granted_at=excluded.granted_at,revoked_by=null,revoked_at=null
            """, UUID.randomUUID(), member, operator, after.name());
        if (granted != 1) throw new IllegalStateException("Required organization role not configured: " + after);
        jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id,before_json,after_json,reason)
            values (?,?,'MEMBER_ROLES_UPDATED','USER',?,cast(? as jsonb),cast(? as jsonb),?)
            """, UUID.randomUUID(), operator, member, roleSnapshot(Set.of(before)), roleSnapshot(Set.of(after)), reason);
    }

    private void lockRoleChanges() {
        // Serialize handovers and permission rechecks within the current organization/schema.
        jdbc.queryForList("select pg_advisory_xact_lock(hashtext(current_schema()), 70121)");
    }

    private RoleCode primaryRole(UUID user) {
        return primaryRole(auth.roles(user));
    }

    private static RoleCode primaryRole(Collection<RoleCode> roles) {
        return roles.stream().max(Comparator.naturalOrder()).orElse(RoleCode.MEMBER);
    }

    private static boolean canEdit(RoleCode actor, RoleCode target) {
        return actor == RoleCode.PRESIDENT || (actor == RoleCode.ADVISOR ? target != RoleCode.PRESIDENT : actor.compareTo(target) > 0);
    }

    private static List<RoleCode> assignableRoles(RoleCode actor, RoleCode target) {
        if (!canEdit(actor, target)) return List.of();
        return Arrays.stream(RoleCode.values())
            .filter(candidate -> actor == RoleCode.PRESIDENT || (actor == RoleCode.ADVISOR ? candidate != RoleCode.PRESIDENT : actor.compareTo(candidate) > 0))
            .toList();
    }

    private static BusinessException roleDenied() {
        return new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "只能调整权限范围内的成员与职务");
    }

    private void requireRestoreAccess(UUID operator) {
        if (!canRestore(operator)) throw roleDenied();
    }

    private boolean canRestore(UUID operator) {
        RoleCode role = primaryRole(operator);
        return role == RoleCode.PRESIDENT || role == RoleCode.ADVISOR;
    }

    private void requireActive(UUID member, boolean lock) {
        var matches = jdbc.queryForList("""
            select m.id from memberships m join users u on u.id=m.user_id
            where m.user_id=? and m.status='ACTIVE' and u.status='NORMAL'
            """ + (lock ? " for update of m, u" : ""), UUID.class, member);
        if (matches.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "ACTIVE_MEMBER_NOT_FOUND", "未找到有效正式成员");
    }

    private static RoleCode parseRole(String code) {
        try { return RoleCode.valueOf(code); }
        catch (IllegalArgumentException e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "MEMBER_ROLE_INVALID", "请选择一个有效职务");
        }
    }

    private static List<RoleCode> ordered(Set<RoleCode> roles) { return roles.stream().sorted().toList(); }

    private String roleSnapshot(Set<RoleCode> roles) {
        try {
            return json.writeValueAsString(Map.of("roles", ordered(roles)));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize role audit data", exception);
        }
    }

    public record RoleView(RoleCode code, String name, boolean assignable) {}
    public record MemberView(UUID userId, String memberNumber, String displayName, String nickname, List<RoleCode> roles, String status, boolean canEditRole) {}
    public record MemberPage(List<MemberView> items, int page, boolean hasMore, boolean canManageRoles, boolean canRestoreMembers) {}
    public record RoleEditor(List<RoleCode> roles, List<RoleCode> assignableRoles) {}
    public record UpdateRoles(@NotNull @Size(min = 1, max = 1) List<@NotBlank String> roles,
                              @NotNull @Size(min = 1, max = 1) List<@NotBlank String> expectedRoles,
                              @NotBlank @Size(max = 500) String reason) {}
    public record RemoveMember(@NotBlank @Size(max=500) String reason) {}
}
