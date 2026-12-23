package org.opensourcepingpong.competition;

import jakarta.validation.Valid;
import java.time.Instant;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.*;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.*;
import org.opensourcepingpong.organization.*;
import org.opensourcepingpong.rating.RatingSettlementService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1")
public class CompetitionController {
  private final JdbcTemplate jdbc; private final AuthorizationService auth; private final ScheduleService schedules; private final RatingSettlementService ratings;
  public CompetitionController(JdbcTemplate jdbc, AuthorizationService auth, ScheduleService schedules, RatingSettlementService ratings){this.jdbc=jdbc;this.auth=auth;this.schedules=schedules;this.ratings=ratings;}
  @GetMapping("/competitions") ApiResponse<?> list(){return ApiResponse.ok(jdbc.queryForList("""
      select c.id,c.title,c.competition_type,c.format,c.status,c.location,c.registration_start,c.registration_end,
             c.registration_scope,c.registration_requires_review,c.start_time,c.created_at,c.max_participants,c.best_of,
             (select count(*) from competition_entries e where e.competition_id=c.id and e.status in ('PENDING','APPROVED')) as participant_count
      from competitions c where c.organization_id=? and c.status<>'DRAFT' and not c.cancelled_from_draft order by c.created_at desc,c.id
      """,OrganizationScope.current().id()));}
  @GetMapping("/competitions/access")
  ApiResponse<?> access(@AuthenticationPrincipal AuthPrincipal p) {
    var scope = OrganizationScope.current();
    var permissions = EnumSet.allOf(Permission.class);
    permissions.removeIf(permission -> !auth.allows(p.userId(),permission));
    if (scope.legacy()) return ApiResponse.ok(Map.of("membership",Map.of("status","ACTIVE"),"roles",
        auth.roles(p.userId()),"permissions",permissions));
    var identity = OrganizationMemberIdentity.find(jdbc,scope.id(),p.userId());
    if (identity == null) throw new BusinessException(HttpStatus.FORBIDDEN,"ORGANIZATION_ACCESS_REQUIRED","当前组织身份已失效");
    var membership = new LinkedHashMap<String,Object>();
    membership.put("status","ACTIVE");
    membership.put("memberNumber",identity.memberNumber());
    membership.put("verifiedName",identity.verifiedName());
    return ApiResponse.ok(Map.of("membership",membership,"roles",Set.of(identity.role()),"permissions",permissions));
  }
  @GetMapping("/competitions/{id}") ApiResponse<?> detail(@PathVariable UUID id){var rows=jdbc.queryForList("""
      select c.*, (select count(*) from competition_entries e where e.competition_id=c.id and e.status in ('PENDING','APPROVED')) as participant_count
      from competitions c where c.id=? and c.status<>'DRAFT' and not c.cancelled_from_draft
      """,id);if(rows.isEmpty())throw missing();return ApiResponse.ok(rows.getFirst());}
  @GetMapping("/admin/competitions")
  ApiResponse<?> adminList(@AuthenticationPrincipal AuthPrincipal p) {
    auth.require(p.userId(), Permission.COMPETITION_MANAGE);
    return ApiResponse.ok(jdbc.queryForList("""
        select id,title,competition_type,format,status,location,registration_end,start_time,best_of,max_participants
        from competitions where organization_id=? order by (status='DRAFT') desc, updated_at desc, id
        """,OrganizationScope.current().id()));
  }
  @GetMapping("/admin/competitions/{id}")
  ApiResponse<?> adminDetail(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    auth.require(p.userId(), Permission.COMPETITION_MANAGE);
    var rows = jdbc.queryForList("""
        select c.*, (select count(*) from matches m where m.competition_id=c.id and m.status='COMPLETED') as completed_matches
        from competitions c where c.id=?
        """, id);
    if (rows.isEmpty()) throw missing();
    var data = new LinkedHashMap<>(rows.getFirst());
    data.put("can_export_exam", "EXAM".equals(data.get("competition_type")) && "FINISHED".equals(data.get("status"))
        && (p.userId().equals(data.get("creator_user_id")) || auth.roles(p.userId()).contains(RoleCode.ADVISOR)));
    return ApiResponse.ok(data);
  }
  @PostMapping("/admin/competitions") ApiResponse<Map<String,UUID>> create(@AuthenticationPrincipal AuthPrincipal p,@Valid @RequestBody Create r){
    auth.require(p.userId(),Permission.COMPETITION_CREATE); validate(r);
    UUID id=UUID.randomUUID();
    jdbc.update("""
        insert into competitions(id,organization_id,title,description,competition_type,event_type,format,status,
          registration_scope,registration_requires_review,max_participants,best_of,location,registration_start,registration_end,start_time,creator_user_id)
        values(?,?,?,?,?, 'SINGLES',?,'DRAFT',?,?,?,?,?,?,?,?,?)
        """,id,OrganizationScope.current().id(),r.title(),r.description(),r.type().name(),r.format().name(),
        registrationScope(r),r.review(),r.maxParticipants(),r.bestOf(),r.location(),Timestamp.from(r.registrationStart()),
        Timestamp.from(r.registrationEnd()),Timestamp.from(r.startTime()),p.userId());
    return ApiResponse.ok(Map.of("id",id));
  }
  @Transactional @PostMapping("/admin/competitions/{id}/publish") ApiResponse<Void> publish(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){transition(p.userId(),id,"publish");return ApiResponse.ok(null);}
  @Transactional @PostMapping("/admin/competitions/{id}/close-registration") ApiResponse<Void> close(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){auth.require(p.userId(),Permission.COMPETITION_MANAGE);var rows=jdbc.queryForList("select status from competitions where id=? for update",id);if(rows.isEmpty())throw missing();CompetitionStateMachine.next(CompetitionStatus.valueOf((String)rows.getFirst().get("status")),"close");Integer approved=jdbc.queryForObject("select count(*) from competition_entries where competition_id=? and status='APPROVED'",Integer.class,id);if(approved==null||approved<2)throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"COMPETITION_INSUFFICIENT_PARTICIPANTS","at least two approved participants required");Integer pending=jdbc.queryForObject("select count(*) from competition_entries where competition_id=? and status='PENDING'",Integer.class,id);if(pending!=null&&pending>0)throw new BusinessException(HttpStatus.CONFLICT,"COMPETITION_PENDING_ENTRIES","请先处理剩余待审核报名，再关闭报名");jdbc.update("update competitions set status='ARRANGING',updated_at=? where id=?",Timestamp.from(Instant.now()),id);return ApiResponse.ok(null);}
  @Transactional
  @PutMapping("/admin/competitions/{id}")
  ApiResponse<Void> update(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id, @Valid @RequestBody Create r) {
    auth.require(p.userId(), Permission.COMPETITION_MANAGE);
    if (r.version() == null) {
      throw new BusinessException(HttpStatus.BAD_REQUEST, "COMPETITION_VERSION_REQUIRED", "请重新读取赛事资料后再编辑");
    }
    validate(r);
    var rows = jdbc.queryForList("""
        select status,registration_scope,competition_type,format,best_of,location,registration_start,registration_end,start_time,version
        from competitions where id=? for update
        """, id);
    if (rows.isEmpty()) throw missing();
    var current = rows.getFirst();
    if (((Number) current.get("version")).longValue() != r.version()) {
      throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_VERSION_CONFLICT", "赛事已被其他人更新，请先核对最新资料再保存");
    }
    if (!Set.of("DRAFT", "REGISTRATION").contains(current.get("status"))) {
      throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_INVALID_STATE", "当前赛事状态不允许编辑");
    }
    Integer activeEntries = jdbc.queryForObject("""
        select count(*) from competition_entries where competition_id=? and status in ('PENDING','APPROVED')
        """, Integer.class, id);
    boolean hasEntries = activeEntries != null && activeEntries > 0;
    if (hasEntries) {
      String type = (String) current.get("competition_type");
      if ((r.type() == CompetitionType.EXAM) != "EXAM".equals(type)) {
        throw new BusinessException(HttpStatus.CONFLICT, "EXAM_TYPE_CHANGE_BLOCKED", "已有报名，不能改为或取消考试赛性质");
      }
      if (!r.format().name().equals(current.get("format")) || ((Number) current.get("best_of")).intValue() != r.bestOf()
          || !r.type().name().equals(type)) {
        throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_RULES_LOCKED", "已有有效报名，不能改变赛事性质、赛制或局制");
      }
      if (activeEntries > r.maxParticipants()) {
        throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "COMPETITION_CAPACITY_BELOW_ENTRIES", "人数上限不能小于已占用名额");
      }
    }
    if ("MEMBERS_ONLY".equals(registrationScope(r)) && !"MEMBERS_ONLY".equals(current.get("registration_scope"))) {
      Integer nonMembers = jdbc.queryForObject("""
          select count(*) from competition_entries e where e.competition_id=? and e.status in ('PENDING','APPROVED')
          and not exists (select 1 from competition_active_members m where m.user_id=e.user_id and m.organization_id=?)
          """, Integer.class, id, OrganizationScope.current().id());
      if (nonMembers != null && nonMembers > 0) {
        throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "COMPETITION_SCOPE_CHANGE_BLOCKED", "请先处理已有的非会员报名");
      }
    }
    jdbc.update("""
        update competitions set title=?,description=?,competition_type=?,format=?,registration_scope=?,registration_requires_review=?,
          max_participants=?,best_of=?,location=?,registration_start=?,registration_end=?,start_time=?,updated_at=?,version=version+1 where id=?
        """, r.title(), r.description(), r.type().name(), r.format().name(), registrationScope(r), r.review(), r.maxParticipants(),
        r.bestOf(), r.location(), Timestamp.from(r.registrationStart()), Timestamp.from(r.registrationEnd()),
        Timestamp.from(r.startTime()), Timestamp.from(Instant.now()), id);
    if (hasEntries && (!Objects.equals(r.location(), current.get("location"))
        || !Objects.equals(r.registrationStart(), instant(current.get("registration_start")))
        || !Objects.equals(r.registrationEnd(), instant(current.get("registration_end")))
        || !Objects.equals(r.startTime(), instant(current.get("start_time"))))) {
      notifyEntrants(id, "赛事安排已变更", "比赛地点或时间已更新，请重新确认赛事安排。");
    }
    return ApiResponse.ok(null);
  }
  public record ArrangementRequest(Long seed, Integer groupCount, String method, String fingerprint) {}
  @PostMapping("/admin/competitions/{id}/arrange") ApiResponse<Void> arrange(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id,@RequestBody(required=false) ArrangementRequest body){
    long seed=body==null||body.seed()==null?System.currentTimeMillis():body.seed();
    schedules.arrange(p.userId(),id,seed,body==null||body.groupCount()==null?1:body.groupCount(),body==null?null:body.method(),body==null?null:body.fingerprint());
    return ApiResponse.ok(null);
  }
  @GetMapping("/admin/competitions/{id}/arrangement-preview") ApiResponse<?> preview(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id,@RequestParam long seed,
      @RequestParam(defaultValue="1") int groupCount,@RequestParam(required=false) String method){return ApiResponse.ok(schedules.preview(p.userId(),id,seed,groupCount,method));}
  @PostMapping("/admin/competitions/{id}/start") ApiResponse<Void> start(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){schedules.start(p.userId(),id);return ApiResponse.ok(null);}
  @PostMapping("/admin/competitions/{id}/enter-result-confirming") ApiResponse<Void> confirming(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){schedules.confirming(p.userId(),id);return ApiResponse.ok(null);}
  @PostMapping("/admin/competitions/{id}/finalize") ApiResponse<Void> finalizeCompetition(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){ratings.finalizeCompetition(p.userId(),id);return ApiResponse.ok(null);}
  @GetMapping("/admin/competitions/{id}/result-preview") ApiResponse<?> resultPreview(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){return ApiResponse.ok(ratings.preview(p.userId(),id));}
  public record CancelRequest(@jakarta.validation.constraints.Size(max=500) String reason) {}
  @Transactional @PostMapping("/admin/competitions/{id}/cancel")
  ApiResponse<Void> cancel(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id,@RequestBody(required=false) @Valid CancelRequest request){
    transition(p.userId(),id,"cancel");
    String reason=request==null||request.reason()==null||request.reason().isBlank()?"赛事组织者取消":request.reason().strip();
    jdbc.update("update competitions set cancel_reason=? where id=?",reason,id);
    notifyEntrants(id,"赛事已取消","取消原因："+reason+"。请勿按原安排前往。");
    return ApiResponse.ok(null);
  }
  private static final String PUBLIC_MATCHES = """
      select m.id,m.round_number,m.match_number,m.group_id,m.status,m.player_a_user_id,m.player_b_user_id,
             a.nickname as player_a_name,b.nickname as player_b_name,m.winner_user_id,m.result_type,
             m.player_a_games,m.player_b_games,m.best_of,m.version,m.next_match_id,m.winner_to_slot
      from matches m join competitions c on c.id=m.competition_id
      left join user_profiles a on a.user_id=m.player_a_user_id
      left join user_profiles b on b.user_id=m.player_b_user_id
      where m.competition_id=? and c.status<>'DRAFT' and not c.cancelled_from_draft
      """;

  @GetMapping("/competitions/{id}/schedule") ApiResponse<?> schedule(@PathVariable UUID id) {
    return ApiResponse.ok(jdbc.queryForList(PUBLIC_MATCHES + " order by m.round_number,m.match_number",id));
  }
  @GetMapping("/competitions/{id}/bracket") ApiResponse<?> bracket(@PathVariable UUID id) {
    return ApiResponse.ok(jdbc.queryForList(PUBLIC_MATCHES + " and m.group_id is null order by m.round_number,m.match_number",id));
  }
  @GetMapping("/competitions/{id}/groups") ApiResponse<?> groups(@PathVariable UUID id){return ApiResponse.ok(jdbc.queryForList("""
      select g.id,g.name,g.group_order,gm.user_id,gm.position
      from competitions c
      join competition_stages s on s.competition_id=c.id
      join competition_groups g on g.stage_id=s.id
      left join competition_group_members gm on gm.group_id=g.id
      where c.id=? and c.status<>'DRAFT' and not c.cancelled_from_draft
      order by g.group_order,gm.position
      """,id));}
  @Transactional
  @PostMapping("/competitions/{id}/entries")
  ApiResponse<Void> enter(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id,
      @Valid @RequestBody(required=false) ExamEntry examEntry) {
    var rows = jdbc.queryForList("""
        select status,max_participants,registration_requires_review,registration_start,registration_end,registration_scope,competition_type
        from competitions where id=? for update
        """, id);
    if (rows.isEmpty()) throw missing();
    var row = rows.getFirst();
    requireRegistrationOpen(row);
    var existing = jdbc.queryForList("select status from competition_entries where competition_id=? and user_id=?", String.class, id, p.userId());
    if (existing.stream().anyMatch(status -> !"CANCELLED".equals(status))) {
      throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_ALREADY_REGISTERED", "你已提交报名");
    }
    if ("MEMBERS_ONLY".equals(row.get("registration_scope"))) {
      Integer active = jdbc.queryForObject("select count(*) from competition_active_members where user_id=? and organization_id=?",
          Integer.class,p.userId(),OrganizationScope.current().id());
      if (active == null || active == 0) throw new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "仅限有效正式成员报名");
    }
    boolean exam = "EXAM".equals(row.get("competition_type"));
    if (exam && examEntry == null) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "EXAM_IDENTITY_REQUIRED", "请填写考试赛所需的姓名和学号");
    }
    Integer count = jdbc.queryForObject("select count(*) from competition_entries where competition_id=? and status in ('PENDING','APPROVED')", Integer.class, id);
    if (count != null && count >= ((Number) row.get("max_participants")).intValue()) {
      throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_FULL", "报名已满");
    }
    String status = (Boolean) row.get("registration_requires_review") ? "PENDING" : "APPROVED";
    Timestamp approvedAt = "APPROVED".equals(status) ? Timestamp.from(Instant.now()) : null;
    int resumed=jdbc.update("""
        update competition_entries set status=?,registered_at=now(),approved_at=?,exam_real_name=?,exam_student_number=?,updated_at=now()
        where competition_id=? and user_id=? and status='CANCELLED'
        """,status,approvedAt,exam?examEntry.realName().strip():null,exam?examEntry.studentNumber().strip():null,id,p.userId());
    if(resumed==1)return ApiResponse.ok(null);
    try {
      jdbc.update("insert into competition_entries(id,competition_id,user_id,status,registered_at,approved_at,exam_real_name,exam_student_number) values(?,?,?,?,?,?,?,?)", ps -> {
        ps.setObject(1, UUID.randomUUID()); ps.setObject(2, id); ps.setObject(3, p.userId()); ps.setString(4, status);
        ps.setTimestamp(5, Timestamp.from(Instant.now()));
        if (approvedAt == null) ps.setNull(6, Types.TIMESTAMP); else ps.setTimestamp(6, approvedAt);
        ps.setString(7, exam ? examEntry.realName().strip() : null);
        ps.setString(8, exam ? examEntry.studentNumber().strip() : null);
      });
    } catch (DuplicateKeyException e) {
      throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_ALREADY_REGISTERED", "你已提交报名");
    }
    return ApiResponse.ok(null);
  }

  public record ExamEntry(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=40) String realName,
                          @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=40) String studentNumber) {}
  @Transactional
  @DeleteMapping("/competitions/{id}/entries/me") ApiResponse<Void> leave(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){var c=jdbc.queryForList("select status,registration_start,registration_end from competitions where id=? for update",id);if(c.isEmpty())throw missing();requireRegistrationOpen(c.getFirst());int changed=jdbc.update("update competition_entries set status='CANCELLED',updated_at=now() where competition_id=? and user_id=? and status in ('PENDING','APPROVED')",id,p.userId());if(changed!=1)throw new BusinessException(HttpStatus.NOT_FOUND,"ENTRY_NOT_FOUND","entry not found");return ApiResponse.ok(null);}
  @GetMapping("/competitions/{id}/entries/me") ApiResponse<?> myEntry(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){
    if(p==null)return ApiResponse.ok(null);
    var rows=jdbc.queryForList("select e.id,e.competition_id,e.user_id,e.status,e.seed_number,e.registered_at,e.approved_at from competition_entries e where e.competition_id=? and e.user_id=?",id,p.userId());
    return ApiResponse.ok(rows.isEmpty()?null:rows.getFirst());
  }
  @GetMapping("/admin/competitions/{id}/entries") ApiResponse<?> entries(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID id){auth.require(p.userId(),Permission.COMPETITION_MANAGE);return ApiResponse.ok(jdbc.queryForList("select e.id,e.user_id,e.status,e.seed_number,e.registered_at,e.approved_at,p.nickname,p.real_name from competition_entries e left join user_profiles p on p.user_id=e.user_id where e.competition_id=? order by e.registered_at",id));}
  @Transactional
  @PostMapping("/admin/competition-entries/{entryId}/approve") ApiResponse<Void> approveEntry(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID entryId){reviewEntry(p.userId(),entryId,true);return ApiResponse.ok(null);}
  @Transactional
  @PostMapping("/admin/competition-entries/{entryId}/reject") ApiResponse<Void> rejectEntry(@AuthenticationPrincipal AuthPrincipal p,@PathVariable UUID entryId){reviewEntry(p.userId(),entryId,false);return ApiResponse.ok(null);}
  private void transition(UUID user,UUID id,String action) {
    auth.require(user, Permission.COMPETITION_MANAGE);
    var rows = jdbc.queryForList("select status from competitions where id=? for update", id);
    if (rows.isEmpty()) throw missing();
    CompetitionStatus from = CompetitionStatus.valueOf((String) rows.getFirst().get("status"));
    CompetitionStatus to = CompetitionStateMachine.next(from, action);
    jdbc.update("update competitions set status=?,cancelled_from_draft=?,updated_at=now(),version=version+1 where id=?",
        to.name(), from == CompetitionStatus.DRAFT && to == CompetitionStatus.CANCELLED, id);
  }
  private void reviewEntry(UUID user,UUID entryId,boolean approve){auth.require(user,Permission.COMPETITION_MANAGE);var rows=jdbc.queryForList("select e.user_id,e.status,e.competition_id,c.status competition_status,c.max_participants from competition_entries e join competitions c on c.id=e.competition_id where e.id=? for update of c",entryId);if(rows.isEmpty())throw new BusinessException(HttpStatus.NOT_FOUND,"ENTRY_NOT_FOUND","entry not found");var entry=rows.getFirst();if(!"REGISTRATION".equals(entry.get("competition_status"))||!"PENDING".equals(entry.get("status")))throw new BusinessException(HttpStatus.CONFLICT,"COMPETITION_INVALID_STATE","entry cannot be reviewed");if(approve){Integer approved=jdbc.queryForObject("select count(*) from competition_entries where competition_id=? and status='APPROVED'",Integer.class,entry.get("competition_id"));if(approved!=null&&approved>=((Number)entry.get("max_participants")).intValue())throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"COMPETITION_FULL","approved participants reached the quota");}Timestamp now=Timestamp.from(Instant.now());int changed=jdbc.update("update competition_entries e set status=?,approved_at=?,updated_at=? from competitions c where e.id=? and e.status='PENDING' and e.competition_id=c.id and c.status='REGISTRATION'",ps->{ps.setString(1,approve?"APPROVED":"REJECTED");if(approve)ps.setTimestamp(2,now);else ps.setNull(2,Types.TIMESTAMP);ps.setTimestamp(3,now);ps.setObject(4,entryId);});if(changed!=1)throw new BusinessException(HttpStatus.CONFLICT,"COMPETITION_INVALID_STATE","entry already reviewed");if(entry.get("user_id") instanceof UUID participant)notifyEntrant(participant,(UUID)entry.get("competition_id"),approve?"比赛报名已通过":"比赛报名未通过",approve?"你已进入参赛名单，请留意后续赛程。":"本次报名未通过，请查看赛事安排。");}
  private void notifyEntrants(UUID competition, String title, String content) {
    for (UUID user : jdbc.queryForList("select user_id from competition_entries where competition_id=? and status in ('PENDING','APPROVED')", UUID.class, competition)) {
      notifyEntrant(user, competition, title, content);
    }
  }
  private void notifyEntrant(UUID user, UUID competition, String title, String content) {
    jdbc.update("""
        insert into notifications(id,organization_id,user_id,notification_type,title,content,related_type,related_id)
        values (?,?,?,'COMPETITION_UPDATE',?,?,'COMPETITION',?)
        """, UUID.randomUUID(), OrganizationScope.current().id(), user, title, content, competition);
  }
  private static void requireRegistrationOpen(Map<String,Object> row){if(!"REGISTRATION".equals(row.get("status")))throw closedRegistration();Instant now=Instant.now();Instant start=instant(row.get("registration_start"));Instant end=instant(row.get("registration_end"));if((start!=null&&now.isBefore(start))||(end!=null&&!now.isBefore(end)))throw closedRegistration();}
  private static Instant instant(Object value){if(value==null)return null;if(value instanceof Instant instant)return instant;if(value instanceof Timestamp timestamp)return timestamp.toInstant();throw new IllegalArgumentException("unsupported time value");}
  private static BusinessException closedRegistration(){return new BusinessException(HttpStatus.CONFLICT,"COMPETITION_REGISTRATION_CLOSED","registration is closed");}
  private static BusinessException missing(){return new BusinessException(HttpStatus.NOT_FOUND,"COMPETITION_NOT_FOUND","competition not found");}
  private static String registrationScope(Create r) { return OrganizationScope.current().legacy() ? r.scope() : "MEMBERS_ONLY"; }
  private static void validate(Create r){if(r.type()==null||r.format()==null||!(r.bestOf()==3||r.bestOf()==5||r.bestOf()==7)||r.registrationStart()==null||r.registrationEnd()==null||r.startTime()==null||r.scope()==null||!Set.of("PUBLIC","MEMBERS_ONLY").contains(r.scope())||!r.registrationStart().isBefore(r.registrationEnd())||r.registrationEnd().isAfter(r.startTime())||(r.format()==CompetitionFormat.SINGLE_ELIMINATION&&r.maxParticipants()>64))throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"VALIDATION_ERROR","invalid competition parameters");}
  public record Create(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=120) String title,String description,CompetitionType type,CompetitionFormat format,@jakarta.validation.constraints.NotBlank String scope,boolean review,@jakarta.validation.constraints.Min(2) int maxParticipants,int bestOf,@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=200) String location,Instant registrationStart,Instant registrationEnd,Instant startTime, @jakarta.validation.constraints.PositiveOrZero Long version){}
}
