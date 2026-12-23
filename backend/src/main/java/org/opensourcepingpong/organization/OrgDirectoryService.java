package org.opensourcepingpong.organization;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrgDirectoryService {
    private static final String ORGANIZATION_SUMMARY = """
        select o.id,o.name,o.kind,o.region,o.description,o.legacy,m.role,
               coalesce(j.status,legacy_application.status) as application_status,
               exists(select 1 from memberships v where v.user_id=viewer.id and v.status='ACTIVE' and o.legacy) as legacy_member
        """;
    private static final String ORGANIZATION_LOOKUP = """
        from organizations o cross join (select cast(? as uuid) as id) viewer
        left join org_memberships m on m.organization_id=o.id and m.user_id=viewer.id and m.left_at is null
        left join lateral (
            select id,status,real_name,reason from org_join_requests where organization_id=o.id and user_id=viewer.id
            order by created_at desc,id desc limit 1
        ) j on true
        left join lateral (
            select status from membership_applications where o.legacy and user_id=viewer.id
            order by created_at desc,id desc limit 1
        ) legacy_application on true
        """;
    private static final String ORGANIZATIONS = ORGANIZATION_SUMMARY + ORGANIZATION_LOOKUP;
    private final JdbcTemplate jdbc;
    private final OrganizationRegions regions;
    OrgDirectoryService(JdbcTemplate jdbc, OrganizationRegions regions) {
        this.jdbc = jdbc;
        this.regions = regions;
    }

    List<OrganizationRegions.Province> provinces() { return regions.provinces(); }

    List<Map<String, Object>> search(UUID user, String query, int page) {
        return jdbc.queryForList(ORGANIZATIONS + """
            where not exists (
                select 1 from regexp_split_to_table(lower(?), '[[:space:]·、，,]+') as terms(word)
                where word<>'' and strpos(lower(o.name),word)=0 and strpos(lower(o.region),word)=0
            )
            order by o.legacy desc,o.name,o.id limit 21 offset ?
            """, user, query.strip(), 20L * (page - 1));
    }
    List<Map<String, Object>> mine(UUID user) {
        return jdbc.queryForList(ORGANIZATIONS + """
            where m.role is not null or coalesce(j.status,legacy_application.status) in ('PENDING','REJECTED','CANCELLED')
              or (o.legacy and exists(select 1 from memberships v where v.user_id=viewer.id and v.status='ACTIVE'))
            order by o.legacy desc,o.name,o.id
            """,user);
    }
    Map<String, Object> detail(UUID user, UUID org) {
        // Only detail exposes the caller's own submission, never directory lists or the member roster.
        return jdbc.queryForList(ORGANIZATION_SUMMARY + """
            , j.id as my_application_id,j.real_name as my_application_real_name,j.reason as my_application_reason
            """ + ORGANIZATION_LOOKUP + " where o.id=?",user,org).stream().findFirst()
            .orElseThrow(() -> error(HttpStatus.NOT_FOUND,"ORG_NOT_FOUND","没有找到这个组织"));
    }

    @Transactional
    UUID create(UUID user, OrgDirectoryController.Profile profile) {
        UUID id = UUID.randomUUID();
        String key = profile.creationKey();
        int inserted = jdbc.update("""
            insert into organizations(id,name,kind,region,description,creation_request_user_id,creation_request_key)
            values(?,?,?,?,?,?,?) on conflict on constraint uq_org_creation_request do nothing
            """,id,profile.name().strip(),profile.kind().name(),regions.requireValid(profile.region()),clean(profile.description()),
            key==null ? null : user,key);
        if (inserted==0) {
            return jdbc.queryForObject("select id from organizations where creation_request_user_id=? and creation_request_key=?",
                UUID.class,user,key);
        }
        jdbc.update("insert into org_memberships(organization_id,user_id,role) values(?,?,'PRESIDENT')",id,user);
        initializeRating(id,user);
        audit(id,user,"CREATE",user);
        return id;
    }
    @Transactional
    void withdrawApplication(UUID user, UUID org, UUID request) {
        lock(org);
        String status = jdbc.queryForList("""
            select status from org_join_requests where organization_id=? and id=? and user_id=?
            """,String.class,org,request,user).stream().findFirst().orElseThrow(() ->
                error(HttpStatus.NOT_FOUND,"ORG_APPLICATION_NOT_FOUND","没有找到你的入会申请"));
        if (!"PENDING".equals(status)) throw conflict("ORG_APPLICATION_REVIEWED","这条申请已处理，不能撤回");
        jdbc.update("update org_join_requests set status='CANCELLED' where organization_id=? and id=?",org,request);
        audit(org,user,"WITHDRAW_APPLICATION",user);
    }
    @Transactional
    void edit(UUID user, UUID org, OrgDirectoryController.Profile profile) {
        lock(org);
        president(org,user);
        String previousRegion = jdbc.queryForObject("select region from organizations where id=?", String.class, org);
        String submittedRegion = clean(profile.region());
        // Allow editing other fields on older organizations without changing their saved region.
        String region = submittedRegion.equals(previousRegion) ? previousRegion : regions.requireValid(submittedRegion);
        jdbc.update("update organizations set name=?,kind=?,region=?,description=? where id=?",
            profile.name().strip(), profile.kind().name(), region, clean(profile.description()), org);
        audit(org,user,"UPDATE_PROFILE",null);
    }
    @Transactional
    UUID apply(UUID user, UUID org, String realName, String reason) {
        lock(org);
        if (role(org,user) != null) throw conflict("ORG_ALREADY_MEMBER","你已经加入该组织");
        if (!jdbc.queryForList("""
            select 1 from org_join_requests where organization_id=? and user_id=? and status='PENDING'
            """,org,user).isEmpty()) throw conflict("ORG_APPLICATION_PENDING","申请已提交，请等待审核");
        UUID id = UUID.randomUUID();
        jdbc.update("""
            insert into org_join_requests(id,organization_id,user_id,real_name,reason,status) values(?,?,?,?,?,'PENDING')
            """,id,org,user,realName.strip(),clean(reason));
        audit(org,user,"APPLY",user);
        return id;
    }
    @Transactional(readOnly = true)
    List<Map<String, Object>> requests(UUID user, UUID org) {
        manager(org,user);
        return jdbc.queryForList("""
            select r.id,r.real_name,r.reason,r.created_at,p.nickname
            from org_join_requests r join users u on u.id=r.user_id join user_profiles p on p.user_id=u.id
            where r.organization_id=? and r.status='PENDING' and u.status='NORMAL' order by r.created_at,r.id
            """,org);
    }
    @Transactional
    void review(UUID user,UUID org,UUID request,boolean approve) {
        lock(org);
        manager(org,user);
        Map<String,Object> row = jdbc.queryForList("""
            select r.user_id,r.status,u.status as user_status from org_join_requests r
            join users u on u.id=r.user_id where r.organization_id=? and r.id=?
            """,org,request).stream().findFirst().orElseThrow(() ->
                error(HttpStatus.NOT_FOUND,"ORG_APPLICATION_NOT_FOUND","没有找到该组织的入会申请"));
        UUID target = (UUID)row.get("user_id");
        if (!"PENDING".equals(row.get("status"))) throw conflict("ORG_APPLICATION_REVIEWED",
            "CANCELLED".equals(row.get("status")) ? "申请人已撤回这条申请" : "这条申请已处理");
        if (approve) {
            if (!"NORMAL".equals(row.get("user_status"))) throw conflict("ORG_ACCOUNT_UNAVAILABLE","该账号当前不可用");
            int changed = jdbc.update("""
                insert into org_memberships(organization_id,user_id,role) values(?,?,'MEMBER')
                on conflict(organization_id,user_id) do update set role='MEMBER',left_at=null,joined_at=clock_timestamp()
                where org_memberships.left_at is not null
                """,org,target);
            if (changed != 1) throw conflict("ORG_ALREADY_MEMBER","此人已经加入该组织");
            initializeRating(org,target);
        }
        jdbc.update("update org_join_requests set status=?,reviewer_user_id=?,reviewed_at=now() where organization_id=? and id=?",
            approve ? "APPROVED" : "REJECTED",user,org,request);
        audit(org,user,approve ? "APPROVE" : "REJECT",target);
    }

    private void initializeRating(UUID org, UUID user) {
        jdbc.update("""
            with initialized as (
              insert into rating_accounts(organization_id,user_id) values(?,?)
              on conflict(organization_id,user_id) do nothing returning organization_id,user_id
            )
            insert into rating_ledger(id,organization_id,user_id,source_type,rating_delta,rating_after,rule_version)
            select gen_random_uuid(),organization_id,user_id,'INITIAL',1400,1400,'V1' from initialized
            """,org,user);
    }

    @Transactional(readOnly = true)
    List<Map<String, Object>> members(UUID user, UUID org) {
        requireMember(org,user);
        return jdbc.queryForList("""
            select m.user_id,m.role,p.nickname,m.joined_at from org_memberships m
            join user_profiles p on p.user_id=m.user_id where m.organization_id=? and m.left_at is null
            order by case m.role when 'PRESIDENT' then 0 when 'ADMIN' then 1 else 2 end,m.joined_at,m.user_id
            """,org);
    }
    @Transactional
    void changeRole(UUID user,UUID org,UUID target,OrgDirectoryController.Appointment desired) {
        lock(org);
        president(org,user);
        String current = activeTarget(org,target);
        if ("PRESIDENT".equals(current)) throw forbidden("会长只能通过移交更换");
        if (current.equals(desired.name())) return;
        jdbc.update("update org_memberships set role=? where organization_id=? and user_id=?",desired.name(),org,target);
        audit(org,user,desired == OrgDirectoryController.Appointment.ADMIN ? "APPOINT_ADMIN" : "REVOKE_ADMIN",target);
    }
    @Transactional
    void remove(UUID user, UUID org, UUID target) {
        lock(org);
        manager(org,user);
        if (!"MEMBER".equals(role(org,target))) throw forbidden("只能移除普通成员");
        leaveMembership(org,user,target,"REMOVE_MEMBER");
    }
    @Transactional
    void leave(UUID user, UUID org) {
        lock(org);
        if ("PRESIDENT".equals(requireMember(org,user))) throw conflict("ORG_TRANSFER_REQUIRED","请先完成会长移交，再退出组织");
        leaveMembership(org,user,user,"LEAVE");
    }
    private void leaveMembership(UUID org,UUID actor,UUID target,String action) {
        jdbc.update("delete from org_presidency_transfers where organization_id=? and to_user_id=?",org,target);
        jdbc.update("update org_memberships set role='MEMBER',left_at=now() where organization_id=? and user_id=?",org,target);
        audit(org,actor,action,target);
    }

    @Transactional(readOnly = true)
    Map<String,Object> transfer(UUID user,UUID org) {
        String current = requireMember(org,user);
        return jdbc.queryForList("""
            select t.from_user_id,t.to_user_id,p.nickname as recipient_nickname
            from org_presidency_transfers t join user_profiles p on p.user_id=t.to_user_id
            where t.organization_id=? and (?='PRESIDENT' or t.to_user_id=?)
            """,org,current,user).stream().findFirst().orElse(null);
    }
    @Transactional
    void nominate(UUID user, UUID org, UUID target) {
        lock(org);
        president(org,user);
        if ("PRESIDENT".equals(activeTarget(org,target))) throw forbidden("不能把会长移交给自己");
        int inserted = jdbc.update("""
            insert into org_presidency_transfers(organization_id,from_user_id,to_user_id) values(?,?,?)
            on conflict(organization_id) do nothing
            """,org,user,target);
        if (inserted == 0) throw conflict("ORG_TRANSFER_PENDING","已有移交等待确认，请先撤回");
        audit(org,user,"PROPOSE_TRANSFER",target);
    }
    @Transactional
    void withdraw(UUID user,UUID org) {
        lock(org);
        president(org,user);
        if (jdbc.update("delete from org_presidency_transfers where organization_id=?",org) > 0)
            audit(org,user,"WITHDRAW_TRANSFER",null);
    }
    @Transactional
    void accept(UUID user,UUID org) {
        lock(org);
        requireMember(org,user);
        var from = jdbc.queryForList("""
            select from_user_id from org_presidency_transfers where organization_id=? and to_user_id=?
            """,UUID.class,org,user).stream().findFirst().orElseThrow(() -> forbidden("只有接任者可以确认移交"));
        if (!"PRESIDENT".equals(role(org,from))) throw conflict("ORG_TRANSFER_CHANGED","原会长职务已变化");
        jdbc.update("update org_memberships set role='ADMIN' where organization_id=? and user_id=?",org,from);
        jdbc.update("update org_memberships set role='PRESIDENT' where organization_id=? and user_id=?",org,user);
        jdbc.update("delete from org_presidency_transfers where organization_id=?",org);
        audit(org,user,"ACCEPT_TRANSFER",from);
    }

    // All organization mutations lock the same row before reading membership or changing state.
    private void lock(UUID org) {
        Boolean legacy = jdbc.queryForList("select legacy from organizations where id=? for update",Boolean.class,org)
            .stream().findFirst().orElseThrow(() -> error(HttpStatus.NOT_FOUND,"ORG_NOT_FOUND","没有找到这个组织"));
        if (legacy) throw conflict("ORG_LEGACY","请从开源乓协原有入口操作");
    }
    private String role(UUID org,UUID user) {
        return jdbc.queryForList("""
            select role from org_memberships where organization_id=? and user_id=? and left_at is null
            """,String.class,org,user).stream().findFirst().orElse(null);
    }
    private String requireMember(UUID org,UUID user) {
        String current = role(org,user);
        if (current == null) throw forbidden("需要先加入该组织");
        return current;
    }
    private void manager(UUID org,UUID user) {
        if (!Set.of("ADMIN","PRESIDENT").contains(requireMember(org,user))) throw forbidden("只有会长和管理员可以操作");
    }
    private void president(UUID org,UUID user) {
        if (!"PRESIDENT".equals(role(org,user))) throw forbidden("只有该组织的会长可以操作");
    }
    private String activeTarget(UUID org,UUID user) {
        return jdbc.queryForList("""
            select m.role from org_memberships m join users u on u.id=m.user_id
            where m.organization_id=? and m.user_id=? and m.left_at is null and u.status='NORMAL'
            """,String.class,org,user).stream().findFirst().orElseThrow(() -> forbidden("该账号不是本组织的有效成员"));
    }
    private void audit(UUID org,UUID actor,String action,UUID target) {
        jdbc.update("insert into org_audit_events(id,organization_id,actor_user_id,operation,target_user_id) values(?,?,?,?,?)",
            UUID.randomUUID(),org,actor,action,target);
    }
    private static String clean(String s) { return s == null ? "" : s.strip(); }
    private static BusinessException forbidden(String msg) { return error(HttpStatus.FORBIDDEN,"PERMISSION_DENIED",msg); }
    private static BusinessException conflict(String code,String msg) { return error(HttpStatus.CONFLICT,code,msg); }
    private static BusinessException error(HttpStatus status,String code,String msg) { return new BusinessException(status,code,msg); }
}
