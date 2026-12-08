package org.opensourcepingpong.membership;
import java.util.*; import org.opensourcepingpong.common.api.BusinessException; import org.opensourcepingpong.organization.*; import org.springframework.http.HttpStatus; import org.springframework.jdbc.core.JdbcTemplate; import org.springframework.stereotype.Service; import org.springframework.transaction.annotation.Transactional;
@Service public class MembershipService { private final MembershipApplicationRepository apps;private final MembershipRepository memberships;private final RatingAccountRepository accounts;private final RatingLedgerRepository ledgers;private final AuthorizationService auth;private final OrganizationRoleRepository roles;private final UserOrganizationRoleRepository userRoles;private final JdbcTemplate jdbc;
 public MembershipService(MembershipApplicationRepository apps,MembershipRepository memberships,RatingAccountRepository accounts,RatingLedgerRepository ledgers,AuthorizationService auth,OrganizationRoleRepository roles,UserOrganizationRoleRepository userRoles,JdbcTemplate jdbc){this.apps=apps;this.memberships=memberships;this.accounts=accounts;this.ledgers=ledgers;this.auth=auth;this.roles=roles;this.userRoles=userRoles;this.jdbc=jdbc;}
 @Transactional public ApplicationView apply(UUID user,ApplyRequest r){
    if(memberships.existsByUserId(user)){
        if(memberships.findByUserId(user).filter(m -> m.getStatus()!=MembershipStatus.ACTIVE).isPresent())
            throw new BusinessException(HttpStatus.CONFLICT,"MEMBERSHIP_REJOIN_NOT_OPEN","现有成员记录已失效，请联系管理人员");
        throw new BusinessException(HttpStatus.CONFLICT,"MEMBERSHIP_ALREADY_ACTIVE","已是正式成员");
    }
    if(apps.existsByUserIdAndStatus(user,ApplicationStatus.PENDING))throw new BusinessException(HttpStatus.CONFLICT,"MEMBERSHIP_APPLICATION_EXISTS","已有待审核申请");
    return view(apps.save(new MembershipApplication(user,r.realName(),r.studentNumber(),r.college(),r.major(),r.grade(),r.phone(),r.reason())));
 }
 public ApplicationView mine(UUID user){return apps.findFirstByUserIdOrderByCreatedAtDescIdDesc(user).map(this::view).orElseThrow(()->new BusinessException(HttpStatus.NOT_FOUND,"MEMBERSHIP_APPLICATION_NOT_FOUND","暂无申请"));}
 public List<ApplicationView> pending(UUID user){auth.require(user,Permission.MEMBERSHIP_REVIEW);return apps.findByStatusOrderByCreatedAtAsc(ApplicationStatus.PENDING).stream().map(this::view).toList();}
 public List<ApplicationView> reviewed(UUID user, ApplicationStatus status) {
    auth.require(user,Permission.MEMBERSHIP_REVIEW);
    if (status != ApplicationStatus.APPROVED && status != ApplicationStatus.REJECTED) {
        throw new BusinessException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请选择已通过或已拒绝");
    }
    return apps.findTop100ByStatusOrderByReviewedAtDescIdAsc(status).stream().map(this::view).toList();
 }
 @Transactional public ApplicationView withdraw(UUID user, UUID id) {
    MembershipApplication app = apps.findForReview(id).filter(row -> user.equals(row.getUserId())).orElseThrow(MembershipService::missing);
    if (app.getStatus() != ApplicationStatus.PENDING) {
      throw new BusinessException(HttpStatus.CONFLICT, "MEMBERSHIP_APPLICATION_ALREADY_REVIEWED", "申请已处理，不能撤回");
    }
    app.withdraw();
    return view(app);
 }
 public MemberIdentity identity(UUID user) {
    return identity(user, auth.roles(user));
 }
 @Transactional(readOnly=true)
 public AccessView access(UUID user) {
    var roles = auth.roles(user);
    return new AccessView(identity(user, roles), roles.stream().sorted().toList(), auth.permissions(roles));
 }
 private MemberIdentity identity(UUID user, Set<RoleCode> roles) {
    return memberships.findByUserId(user).map(member -> new MemberIdentity(member.getStatus(), member.getMemberNumber(),
        roles.stream().sorted().toList(), apps.findFirstByUserIdAndStatusOrderByCreatedAtDescIdDesc(user, ApplicationStatus.APPROVED)
            .map(MembershipApplication::getRealName).map(String::strip).filter(name -> !name.isBlank()).orElse(null))).orElse(null);
 }
 public record MemberIdentity(MembershipStatus status, String memberNumber, List<RoleCode> roles, String verifiedName) {}
 public record AccessView(MemberIdentity membership, List<RoleCode> roles, Set<Permission> permissions) {}
 public ApplicationDetail detail(UUID reviewer, UUID id) {
    auth.require(reviewer, Permission.MEMBERSHIP_REVIEW);
    return jdbc.query("""
        select a.id,a.real_name,a.student_number,a.college,a.major,a.grade,a.phone,a.reason,a.status,
               a.review_comment,a.created_at,a.reviewed_at,
               exists(select 1 from membership_applications b join memberships m on m.user_id=b.user_id
                 where b.user_id<>a.user_id and b.status='APPROVED' and m.status='ACTIVE'
                   and lower(btrim(b.student_number))=lower(btrim(a.student_number))) duplicate_student_number
        from membership_applications a where a.id=?
        """, (rs, row) -> new ApplicationDetail(rs.getObject("id", UUID.class), rs.getString("real_name"),
            rs.getString("student_number"), rs.getString("college"), rs.getString("major"), rs.getString("grade"),
            rs.getString("phone"), rs.getString("reason"), rs.getString("status"), rs.getString("review_comment"),
            timestamp(rs.getTimestamp("created_at")), timestamp(rs.getTimestamp("reviewed_at")), rs.getBoolean("duplicate_student_number")), id)
        .stream().findFirst().orElseThrow(MembershipService::missing);
 }

 @Transactional public void review(UUID reviewer, UUID id, boolean approve, String comment) {
    auth.require(reviewer, Permission.MEMBERSHIP_REVIEW);
    MembershipApplication app = apps.findForReview(id).orElseThrow(MembershipService::missing);
    if (app.getStatus() != ApplicationStatus.PENDING) {
        throw new BusinessException(HttpStatus.CONFLICT, "MEMBERSHIP_APPLICATION_ALREADY_REVIEWED", "申请已审核");
    }
    app.review(reviewer, approve, comment);
    if (approve) {
        memberships.save(new Membership(app.getUserId(), "OSC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT)));
        accounts.save(new RatingAccount(app.getUserId()));
        ledgers.save(RatingLedger.initial(app.getUserId()));
        if (auth.roles(app.getUserId()).isEmpty()) {
            OrganizationRole member = roles.findByCode(RoleCode.MEMBER).orElseThrow();
            userRoles.save(new UserOrganizationRole(app.getUserId(), member.getId(), reviewer));
        }
    }
    createReviewNotification(app.getUserId(), id, approve, comment);
    jdbc.update("""
        insert into audit_logs(id,operator_user_id,action,target_type,target_id,before_json,after_json)
        values (?,?,'MEMBERSHIP_REVIEWED','MEMBERSHIP_APPLICATION',?,
               jsonb_build_object('status','PENDING'),jsonb_build_object('status',cast(? as text)))
        """, UUID.randomUUID(), reviewer, id, app.getStatus().name());
 }

 private static BusinessException missing() {
    return new BusinessException(HttpStatus.NOT_FOUND, "MEMBERSHIP_APPLICATION_NOT_FOUND", "申请不存在");
 }

 private static java.time.Instant timestamp(java.sql.Timestamp value) { return value == null ? null : value.toInstant(); }
 public record ApplicationDetail(UUID id, String realName, String studentNumber, String college, String major,
     String grade, String phone, String reason, String status, String reviewComment,
     java.time.Instant createdAt, java.time.Instant reviewedAt, boolean duplicateStudentNumber) {}
 private void createReviewNotification(UUID user,UUID application,boolean approved,String comment){String title=approved?"入会申请已通过":"入会申请未通过";String content=comment==null||comment.isBlank()?title:title+"："+comment;jdbc.update("insert into notifications(id,user_id,notification_type,title,content,related_type,related_id) values(?,?,?,?,?,'MEMBERSHIP',?)",UUID.randomUUID(),user,"MEMBERSHIP_REVIEW",title,content,application);}
 private ApplicationView view(MembershipApplication a){return new ApplicationView(a.getId(),a.getUserId(),a.getStatus().name(),a.getRealName(),a.getCreatedAt(),a.getReviewedAt(),a.getReviewComment());}
 public record ApplyRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=40) String realName,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=40) String studentNumber,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=100) String college,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=100) String major,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=40) String grade,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=30) String phone,@jakarta.validation.constraints.Size(max=500) String reason){}
 public record ApplicationView(UUID id, UUID userId, String status, String realName,
     java.time.Instant createdAt, java.time.Instant reviewedAt, String reviewComment) {}
}
