package org.opensourcepingpong.organization;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.auth.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Exercises the real HTTP handlers, permission checks, and PostgreSQL tables. */
@SpringBootTest
@org.springframework.context.annotation.Import(org.opensourcepingpong.organization.LegacyContractTestPolicy.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class MemberAdministrationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;
    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactions;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Test
    void passwordChangeInvalidatesPreviouslyIssuedAccessAndRefresh() throws Exception {
        UUID user=signedUser("密码修改验收");
        String oldPassword=UUID.randomUUID().toString(), newPassword=UUID.randomUUID().toString();
        String email=account(user)+"@example.invalid";
        jdbc.update("update users set password_hash=?,login_email=? where id=?",passwordEncoder.encode(oldPassword),email,user);
        var signed=mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("identifier",email,"password",oldPassword))))
            .andExpect(status().isOk()).andReturn().getResponse();
        var tokens=json.readTree(signed.getContentAsByteArray()).path("data");
        String bearer="Bearer "+tokens.path("accessToken").asText();
        mvc.perform(put("/api/v1/auth/password").header("Authorization",bearer).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("currentPassword",oldPassword,"newPassword",newPassword))))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/users/me").header("Authorization",bearer)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("refreshToken",tokens.path("refreshToken").asText())))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("identifier",email,"password",newPassword))))
            .andExpect(status().isOk());
    }

    @Test
    void personalAccessDistinguishesAllSevenRolesAndProtectsMutations() throws Exception {
        String endpoint = "/api/v1/membership/me/access";
        mvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
        UUID ordinary = signedUser("普通账号");
        mvc.perform(get(endpoint).header("Authorization", bearer(ordinary))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.membership").isEmpty()).andExpect(jsonPath("$.data.roles").isEmpty())
            .andExpect(jsonPath("$.data.permissions").isEmpty());
        for (RoleCode role : RoleCode.values()) {
            UUID user = signedUser("职务验收");
            jdbc.update("insert into memberships(id,user_id,member_number,status,joined_at) values (?,?,?,'ACTIVE',now())",
                UUID.randomUUID(),user,"QA-"+user.toString().substring(0,12));
            grant(user,role);
            var result = mvc.perform(get(endpoint).header("Authorization",bearer(user))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.membership.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.roles[0]").value(role.name())).andReturn().getResponse();
            var permissions = json.readTree(result.getContentAsByteArray()).path("data").path("permissions");
            Set<String> codes = new HashSet<>();
            permissions.forEach(permission -> codes.add(permission.asText()));
            assertEquals(role != RoleCode.MEMBER, codes.contains("MEMBERSHIP_REVIEW"));
            assertEquals(role != RoleCode.MEMBER, codes.contains("COMPETITION_MANAGE"));
            assertEquals(role != RoleCode.MEMBER, codes.contains("ROLE_MANAGE"));
        }
    }

    @Test
    void myActivityReturnsOnlyTheCurrentUsersRecords() throws Exception {
        UUID user = signedUser("本人"), other = signedUser("另一账号");
        UUID contest = UUID.randomUUID(), ownPlay = UUID.randomUUID(), joinedPlay = UUID.randomUUID();
        UUID otherMarket = UUID.randomUUID(), ownMarket = UUID.randomUUID(), forum = UUID.randomUUID();
        jdbc.update("""
            insert into competitions(id,title,competition_type,event_type,format,status,registration_scope,
                registration_requires_review,max_participants,best_of,location,creator_user_id)
            values (?,'本人报名赛事','DAILY','SINGLES','ROUND_ROBIN','REGISTRATION','PUBLIC',false,8,3,'球场',?)
            """, contest, other);
        jdbc.update("insert into competition_entries(id,competition_id,user_id,status,registered_at) values(?,?,?,'APPROVED',now())",
            UUID.randomUUID(),contest,user);
        jdbc.update("""
            insert into community_posts(id,post_type,title,content,author_user_id,status)
            values (?,'MEETUP','我发起的约球','内容',?,'PUBLISHED'), (?,'MEETUP','我加入的约球','内容',?,'PUBLISHED'),
                   (?,'MARKETPLACE','他人二手','内容',?,'ON_SALE'), (?,'MARKETPLACE','我的二手','内容',?,'SOLD')
            """,ownPlay,user,joinedPlay,other,otherMarket,other,ownMarket,user);
        jdbc.update("insert into meetup_participants(id,post_id,user_id) values(?,?,?)",UUID.randomUUID(),joinedPlay,user);
        jdbc.update("insert into forum_posts(id,author_user_id,category,title,content) values(?,?,'TEST','我的帖子','内容')",forum,user);
        mvc.perform(get("/api/v1/users/me/activity/posts")).andExpect(status().isUnauthorized());
        assertEquals(Set.of(contest), activityIds(user,"competitions"));
        assertEquals(Set.of(), activityIds(other,"competitions"));
        assertEquals(Set.of(ownPlay,joinedPlay), activityIds(user,"play"));
        assertEquals(Set.of(ownPlay,ownMarket,forum), activityIds(user,"posts"));
        assertEquals(Set.of(joinedPlay,otherMarket), activityIds(other,"posts"));
    }

    private Set<UUID> activityIds(UUID user,String section) throws Exception {
        var response = mvc.perform(get("/api/v1/users/me/activity/{section}",section).header("Authorization",bearer(user)))
            .andExpect(status().isOk()).andReturn().getResponse();
        Set<UUID> ids = new HashSet<>();
        json.readTree(response.getContentAsByteArray()).path("data").path("items")
            .forEach(row -> ids.add(UUID.fromString(row.path("id").asText())));
        return ids;
    }

    @Test
    void applicantCanBeReviewedAndAppointedWithoutChangingInitialRating() throws Exception {
        UUID president = signedUser("会长");
        UUID advisor = signedUser("指导老师");
        UUID reviewer = signedUser("副部长");
        UUID applicant = signedUser("新球友");
        grant(president, RoleCode.PRESIDENT);
        grant(advisor, RoleCode.ADVISOR);
        grant(reviewer, RoleCode.VICE_MINISTER);

        UUID application = apply(applicant);
        String detail = "/api/v1/admin/membership/applications/" + application;
        mvc.perform(get(detail)).andExpect(status().isUnauthorized());
        mvc.perform(get(detail).header("Authorization", bearer(applicant))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/membership/applications").header("Authorization", bearer(reviewer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data[*].studentNumber").isEmpty());
        mvc.perform(get(detail).header("Authorization", bearer(reviewer))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.nickname").value(nickname(applicant,"新球友")))
            .andExpect(jsonPath("$.data.studentNumber").doesNotExist())
            .andExpect(jsonPath("$.data.college").doesNotExist())
            .andExpect(jsonPath("$.data.phone").doesNotExist())
            .andExpect(jsonPath("$.data.reason").value("参加训练"));
        change(advisor, applicant, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isNotFound());
        review(reviewer, application, "approve").andExpect(status().isOk());
        entityManager.flush();
        review(advisor, application, "reject").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEMBERSHIP_APPLICATION_ALREADY_REVIEWED"));

        mvc.perform(get("/api/v1/admin/members").param("query", "验收申请人").header("Authorization", bearer(reviewer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.canManageRoles").value(true))
            .andExpect(jsonPath("$.data.items[0].displayName").value("验收申请人"))
            .andExpect(jsonPath("$.data.items[0].studentNumber").doesNotExist())
            .andExpect(jsonPath("$.data.items[0].phone").doesNotExist());
        mvc.perform(get("/api/v1/admin/members").header("Authorization", bearer(applicant))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/members").header("Authorization", bearer(president))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.canManageRoles").value(true));
        mvc.perform(get("/api/v1/organization/roles").header("Authorization", bearer(president))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[5].assignable").value(true));

        change(applicant, applicant, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isForbidden());
        change(reviewer, applicant, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isForbidden());
        change(advisor, applicant, List.of("PRESIDENT"), List.of("MEMBER")).andExpect(status().isForbidden());
        change(advisor, applicant, List.of(), List.of("MEMBER")).andExpect(status().isBadRequest());
        change(president, applicant, List.of("MINISTER", "VICE_MINISTER"), List.of("MEMBER")).andExpect(status().isBadRequest());
        change(president, applicant, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0]").value("MINISTER"));
        change(advisor, applicant, List.of("VICE_PRESIDENT"), List.of("MEMBER")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEMBER_ROLE_CONFLICT"));
        mvc.perform(get("/api/v1/members/{id}/roles", applicant).header("Authorization", bearer(applicant)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data[0]").value("MINISTER"));
        mvc.perform(get(detail).header("Authorization", bearer(applicant))).andExpect(status().isOk());
        change(advisor, applicant, List.of("MEMBER"), List.of("MINISTER")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(get(detail).header("Authorization", bearer(applicant))).andExpect(status().isForbidden());
        change(advisor, applicant, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isOk());

        assertEquals("ACTIVE", jdbc.queryForObject("select status from memberships where user_id=?", String.class, applicant));
        assertEquals(1400, jdbc.queryForObject("select current_rating from rating_accounts where user_id=?", Integer.class, applicant));
        assertEquals(1, count("select count(*) from rating_ledger where user_id=? and source_type='INITIAL' and rating_after=1400", applicant));
        assertEquals(1, count("select count(*) from audit_logs where target_id=? and action='MEMBERSHIP_REVIEWED' and after_json->>'status'='APPROVED'", application));
        assertEquals(3, count("select count(*) from audit_logs where target_id=? and action='MEMBER_ROLES_UPDATED' and reason='测试任免'", applicant));
        assertEquals(1, count("""
            select count(*) from user_organization_roles ur join organization_roles r on r.id=ur.role_id
            where ur.user_id=? and r.code='MINISTER' and ur.revoked_at is null
            """, applicant));
    }

    @Test
    void requestCannotEditDisabledOrInactiveTargetAndFailureLeavesNoAudit() throws Exception {
        UUID advisor = signedUser("老师");
        UUID target = signedUser("成员");
        grant(advisor, RoleCode.ADVISOR);
        jdbc.update("insert into memberships(id,user_id,member_number,status,joined_at) values (?,?,?,'ACTIVE',now())",
            UUID.randomUUID(), target, "QA-" + target.toString().substring(0, 12));
        jdbc.update("update users set status='DISABLED' where id=?", target);
        change(advisor, target, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isNotFound());
        jdbc.update("update users set status='NORMAL' where id=?", target);
        jdbc.update("update memberships set status='LEFT' where user_id=?", target);
        change(advisor, target, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isNotFound());
        assertEquals(0, count("select count(*) from audit_logs where target_id=?", target));
    }

    @Test
    void removalRevokesMembershipAndQrWithoutDeletingHistoryOrManagers() throws Exception {
        UUID manager = signedUser("部长");
        UUID protectedUser = signedUser("老师");
        UUID member = signedUser("普通成员");
        grant(manager,RoleCode.MINISTER);
        grant(protectedUser,RoleCode.ADVISOR);
        UUID regularApplication=apply(member), protectedApplication=apply(protectedUser);
        review(manager,regularApplication,"approve").andExpect(status().isOk());
        review(manager,protectedApplication,"approve").andExpect(status().isOk());
        entityManager.flush();
        var qr = mvc.perform(post("/api/v1/membership/me/qr").header("Authorization",bearer(member)))
            .andExpect(status().isOk()).andReturn().getResponse();
        String token = json.readTree(qr.getContentAsString()).path("data").path("token").asText();
        mvc.perform(get("/api/v1/public/member-verifications/{token}",token)).andExpect(status().isOk());
        remove(member,member).andExpect(status().isForbidden());
        remove(manager,protectedUser).andExpect(status().isForbidden());
        entityManager.clear();
        remove(manager,member).andExpect(status().isOk());
        remove(manager,member).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/membership/me").header("Authorization",bearer(member)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REMOVED")).andExpect(jsonPath("$.data.roles").isEmpty());
        mvc.perform(get("/api/v1/public/member-verifications/{token}",token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/membership/me/qr").header("Authorization",bearer(member))).andExpect(status().isForbidden());
        assertEquals(1,count("select count(*) from users where id=?",member));
        assertEquals(1,count("select count(*) from rating_accounts where user_id=? and current_rating=1400",member));
        assertEquals(1,count("select count(*) from rating_ledger where user_id=? and source_type='INITIAL'",member));
        assertEquals(1,count("select count(*) from audit_logs where target_id=? and action='MEMBER_REMOVED'",member));
        assertEquals(1,count("select count(*) from notifications where user_id=? and notification_type='MEMBER_REMOVED'",member));
    }

    private ResultActions remove(UUID operator,UUID member) throws Exception {
        return mvc.perform(post("/api/v1/admin/members/{id}/remove",member).header("Authorization",bearer(operator))
            .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"成员确认退出管理名单\"}"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void simultaneousApprovalsPersistOnlyOneMembershipRatingNotificationAndAudit() throws Exception {
        var tx = new TransactionTemplate(transactions);
        List<UUID> users = tx.execute(status -> {
            UUID advisor = signedUser("老师");
            UUID president = signedUser("会长");
            UUID applicant = signedUser("申请者");
            grant(advisor, RoleCode.ADVISOR);
            grant(president, RoleCode.PRESIDENT);
            return List.of(advisor, president, applicant);
        });
        UUID applicant = users.get(2);
        UUID app = null;
        try {
            app = apply(applicant);
            UUID id = app;
            try (var workers = Executors.newFixedThreadPool(2)) {
                var ready = new CyclicBarrier(2);
                var first = workers.submit(() -> { ready.await(5, TimeUnit.SECONDS); return review(users.get(0), id, "approve").andReturn().getResponse().getStatus(); });
                var second = workers.submit(() -> { ready.await(5, TimeUnit.SECONDS); return review(users.get(1), id, "approve").andReturn().getResponse().getStatus(); });
                assertEquals(List.of(200, 409), List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)).stream().sorted().toList());
            }
            assertEquals(1, count("select count(*) from memberships where user_id=?", applicant));
            assertEquals(1, count("select count(*) from rating_ledger where user_id=? and source_type='INITIAL'", applicant));
            assertEquals(1, count("select count(*) from notifications where user_id=? and notification_type='MEMBERSHIP_REVIEW'", applicant));
            assertEquals(1, count("select count(*) from audit_logs where target_id=? and action='MEMBERSHIP_REVIEWED'", app));
        } finally {
            // Only clean fixtures created by this test, keyed by the exact fixture UUIDs.
            tx.executeWithoutResult(status -> {
                jdbc.update("delete from audit_logs where target_type='MEMBERSHIP_APPLICATION' and target_id in (select id from membership_applications where user_id=?)", applicant);
                jdbc.update("delete from membership_applications where user_id=?", applicant);
                jdbc.update("delete from memberships where user_id=?", applicant);
                jdbc.update("delete from rating_ledger where user_id=?", applicant);
                jdbc.update("delete from rating_accounts where user_id=?", applicant);
                jdbc.update("delete from notifications where user_id=?", applicant);
                for (UUID user : users) {
                    jdbc.update("delete from user_organization_roles where user_id=?", user);
                    jdbc.update("delete from user_profiles where user_id=?", user);
                    jdbc.update("delete from users where id=?", user);
                }
            });
        }
    }

    @Test
    void hierarchyChecksTheTargetAndTheRequestedRoleAndTransfersBothOffices() throws Exception {
        UUID president = activeWithRole(RoleCode.PRESIDENT), advisor = activeWithRole(RoleCode.ADVISOR);
        UUID vice = activeWithRole(RoleCode.VICE_PRESIDENT), minister = activeWithRole(RoleCode.MINISTER);
        UUID assistant = activeWithRole(RoleCode.VICE_MINISTER), member = activeWithRole(RoleCode.MEMBER);
        for (UUID target : List.of(vice, president, advisor)) {
            change(vice, target, List.of("MEMBER"), List.of(roleOf(target).name())).andExpect(status().isForbidden());
        }
        for (UUID target : List.of(minister, vice, president, advisor)) {
            change(minister, target, List.of("MEMBER"), List.of(roleOf(target).name())).andExpect(status().isForbidden());
        }
        for (UUID target : List.of(assistant, minister, vice, president, advisor)) {
            change(assistant, target, List.of("MEMBER"), List.of(roleOf(target).name())).andExpect(status().isForbidden());
        }
        change(assistant, member, List.of("VICE_MINISTER"), List.of("MEMBER")).andExpect(status().isForbidden());
        change(minister, member, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isForbidden());
        change(vice, member, List.of("PRESIDENT"), List.of("MEMBER")).andExpect(status().isForbidden());
        change(vice, member, List.of("MINISTER"), List.of("MEMBER")).andExpect(status().isOk());
        change(minister, assistant, List.of("MEMBER"), List.of("VICE_MINISTER")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/members/{id}/role-options", assistant).header("Authorization", bearer(minister)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.assignableRoles.length()").value(2));
        change(advisor, president, List.of("MEMBER"), List.of("PRESIDENT")).andExpect(status().isForbidden());
        change(president, president, List.of("PRESIDENT"), List.of("PRESIDENT")).andExpect(status().isOk());
        change(president, member, List.of("ADVISOR"), List.of("MINISTER")).andExpect(status().isOk());
        assertEquals(RoleCode.VICE_PRESIDENT, roleOf(advisor));
        change(member, assistant, List.of("ADVISOR"), List.of("MEMBER")).andExpect(status().isOk());
        assertEquals(RoleCode.VICE_PRESIDENT, roleOf(member));
        change(president, minister, List.of("PRESIDENT"), List.of("MINISTER")).andExpect(status().isOk());
        assertEquals(RoleCode.PRESIDENT, roleOf(minister));
        assertEquals(RoleCode.VICE_PRESIDENT, roleOf(president));
        change(president, assistant, List.of("MEMBER"), List.of("ADVISOR")).andExpect(status().isForbidden());
        change(minister, assistant, List.of("VICE_MINISTER"), List.of("ADVISOR")).andExpect(status().isOk());
        change(minister, minister, List.of("MEMBER"), List.of("PRESIDENT")).andExpect(status().isOk());
        assertEquals(RoleCode.MEMBER, roleOf(minister));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void simultaneousPresidentHandoversFromTheSameAccountAllowOnlyOne() throws Exception {
        var tx = new TransactionTemplate(transactions);
        List<UUID> users = tx.execute(status -> List.of(activeWithRole(RoleCode.PRESIDENT),
            activeWithRole(RoleCode.MEMBER), activeWithRole(RoleCode.MEMBER)));
        UUID original = users.getFirst();
        try {
            try (var workers = Executors.newFixedThreadPool(2)) {
                var ready = new CyclicBarrier(2);
                Callable<Integer> first = () -> { ready.await(5, TimeUnit.SECONDS); return change(original, users.get(1),
                    List.of("PRESIDENT"), List.of("MEMBER")).andReturn().getResponse().getStatus(); };
                Callable<Integer> second = () -> { ready.await(5, TimeUnit.SECONDS); return change(original, users.get(2),
                    List.of("PRESIDENT"), List.of("MEMBER")).andReturn().getResponse().getStatus(); };
                var a = workers.submit(first);
                var b = workers.submit(second);
                assertEquals(List.of(200, 403), List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)).stream().sorted().toList());
            }
            assertEquals(RoleCode.VICE_PRESIDENT, roleOf(original));
            assertEquals(Set.of(RoleCode.PRESIDENT, RoleCode.MEMBER), Set.of(roleOf(users.get(1)), roleOf(users.get(2))));
        } finally {
            tx.executeWithoutResult(status -> {
                for (UUID user : users) {
                    jdbc.update("delete from audit_logs where target_id=?", user);
                    jdbc.update("delete from user_organization_roles where user_id=?", user);
                    jdbc.update("delete from memberships where user_id=?", user);
                    jdbc.update("delete from user_profiles where user_id=?", user);
                    jdbc.update("delete from users where id=?", user);
                }
            });
        }
    }

    private UUID activeWithRole(RoleCode role) {
        UUID user = signedUser(role.name());
        jdbc.update("insert into memberships(id,user_id,member_number,status,joined_at) values (?,?,?,'ACTIVE',now())",
            UUID.randomUUID(), user, "QA-" + user.toString().substring(0, 12));
        grant(user, role);
        return user;
    }

    private RoleCode roleOf(UUID user) {
        return RoleCode.valueOf(jdbc.queryForObject("""
            select r.code from user_organization_roles ur join organization_roles r on r.id=ur.role_id
            where ur.user_id=? and ur.revoked_at is null
            """, String.class, user));
    }

    private UUID signedUser(String name) {
        UUID user = UUID.randomUUID();
        jdbc.update("insert into users(id,account,password_hash,status) values (?,?,?,'NORMAL')",
            user, account(user), "unused-by-jwt-test");
        jdbc.update("insert into user_profiles(user_id,nickname) values (?,?)", user, nickname(user,name));
        return user;
    }
    private static String nickname(UUID user,String base) { return base+"-"+user.toString().substring(0,8); }

    private void grant(UUID user, RoleCode role) {
        jdbc.update("""
            insert into user_organization_roles(id,user_id,role_id,granted_by,granted_at)
            select ?,?,id,?,now() from organization_roles where code=?
            """, UUID.randomUUID(), user, user, role.name());
    }

    private UUID apply(UUID applicant) throws Exception {
        var response = mvc.perform(post("/api/v1/membership/applications").header("Authorization", bearer(applicant))
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"realName":"验收申请人","reason":"参加训练"}
                """)).andExpect(status().isOk()).andReturn().getResponse();
        return UUID.fromString(json.readTree(response.getContentAsString()).path("data").path("id").asText());
    }

    private ResultActions change(UUID operator, UUID target, List<String> roles, List<String> expected) throws Exception {
        return mvc.perform(put("/api/v1/admin/members/{id}/roles", target).header("Authorization", bearer(operator))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("roles", roles, "expectedRoles", expected, "reason", "测试任免"))));
    }

    private ResultActions review(UUID reviewer, UUID id, String decision) throws Exception {
        return mvc.perform(post("/api/v1/admin/membership/applications/{id}/{decision}", id, decision)
            .header("Authorization", bearer(reviewer)));
    }

    private int count(String sql, UUID id) { return jdbc.queryForObject(sql, Integer.class, id); }
    private String bearer(UUID user) { return "Bearer " + jwt.issueAccess(new AuthPrincipal(user, account(user))); }
    private String account(UUID user) { return "qa_mem_" + user.toString().replace("-", "").substring(0, 22); }
}
