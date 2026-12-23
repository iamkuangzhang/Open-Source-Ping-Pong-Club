package org.opensourcepingpong.rating;

import java.util.*;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.competition.CompetitionStateMachine;
import org.opensourcepingpong.competition.CompetitionStatus;
import org.opensourcepingpong.competition.GroupStandingsService;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.OrganizationScope;
import org.opensourcepingpong.organization.Permission;
import org.opensourcepingpong.rating.domain.RatingCalculator;
import org.opensourcepingpong.rating.domain.RatingChange;
import org.opensourcepingpong.rating.domain.Winner;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

/** Settles a rated competition once, in stage_order→round_number→match_number slot order. */
@Service
public class RatingSettlementService {
  static final String MATCH_QUERY =
      "select m.id,m.player_a_user_id,m.player_b_user_id,m.winner_user_id,m.loser_user_id,s.stage_order,m.round_number,m.match_number"
      + " from matches m join competition_stages s on s.id=m.stage_id"
      + " where m.competition_id=? and m.status='COMPLETED' and m.rating_eligible and m.result_type in ('NORMAL','RETIREMENT')"
      + " order by s.stage_order asc,m.round_number asc,m.match_number asc,m.completed_at asc,m.id asc";

  private final JdbcTemplate jdbc;
  private final AuthorizationService authorization;
  private final GroupStandingsService standings;
  public RatingSettlementService(JdbcTemplate jdbc, AuthorizationService authorization, GroupStandingsService standings) {
    this.jdbc = jdbc; this.authorization = authorization; this.standings = standings;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public SettlementPreview preview(UUID operator, UUID id) {
    authorization.require(operator, Permission.COMPETITION_FINALIZE);
    var competition = competition("select title,competition_type,status from competitions where id=? and organization_id=?", id);
    String status = (String) competition.get("status"), type = (String) competition.get("competition_type");
    if (!Set.of("RUNNING", "RESULT_CONFIRMING").contains(status)) {
      throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_INVALID_STATE", "赛事尚未进入比赛阶段或已锁定");
    }
    var counts = jdbc.queryForMap("""
        select count(*) filter (where result_type is distinct from 'BYE') total,
               count(*) filter (where status='COMPLETED' and result_type is distinct from 'BYE') completed,
               count(*) filter (where result_type='BYE') byes
        from matches where competition_id=?
        """, id);
    int total = ((Number) counts.get("total")).intValue(), completed = ((Number) counts.get("completed")).intValue();
    var groups = standings.list(id);
    var blockers = new ArrayList<String>();
    if (total == 0 || completed != total) blockers.add("请先完成所有应打的场次");
    for (var group : groups) {
      if (!group.completed()) blockers.add(group.name() + "尚未打完");
      else if (group.rows().stream().anyMatch(r -> "TIE_UNRESOLVED".equals(r.tieStatus()))) blockers.add(group.name() + "还有并列名次待裁定");
    }
    var champions = jdbc.queryForList("""
        select p.nickname from matches m join user_profiles p on p.user_id=m.winner_user_id
        where m.competition_id=? and m.group_id is null and m.next_match_id is null and m.status='COMPLETED'
        """, String.class, id);
    var deltas = new LinkedHashMap<UUID, RatingEstimate>();
    int counted = 0;
    if ("RATED".equals(type)) {
      var accounts = new HashMap<UUID, RatingEstimate>();
      jdbc.query("""
          select m.user_id, p.nickname, r.current_rating from competition_active_members m
          join user_profiles p on p.user_id=m.user_id
          left join rating_accounts r on r.user_id=m.user_id and r.organization_id=m.organization_id
          where m.organization_id=? and exists (select 1 from matches x where x.competition_id=? and m.user_id in (x.player_a_user_id,x.player_b_user_id))
          """, rs -> {
            UUID user = rs.getObject("user_id", UUID.class);
            Integer rating = rs.getObject("current_rating", Integer.class);
            accounts.put(user, new RatingEstimate(user, rs.getString("nickname"), rating, rating));
          }, OrganizationScope.current().id(), id);
      for (var match : jdbc.queryForList(MATCH_QUERY, id)) {
        UUID a = (UUID) match.get("player_a_user_id"), b = (UUID) match.get("player_b_user_id");
        if (!accounts.containsKey(a) || !accounts.containsKey(b)) continue;
        var ar = deltas.getOrDefault(a, accounts.get(a));
        var br = deltas.getOrDefault(b, accounts.get(b));
        if (ar.after() == null || br.after() == null) {
          String missingAccount = "有正式成员缺少积分账户，请联系管理人员核查";
          if (!blockers.contains(missingAccount)) blockers.add(missingAccount);
          continue;
        }
        var change = RatingCalculator.calculate(ar.after(), br.after(), a.equals(match.get("winner_user_id")) ? Winner.A : Winner.B);
        deltas.put(a, new RatingEstimate(a, ar.name(), ar.before(), change.afterA()));
        deltas.put(b, new RatingEstimate(b, br.name(), br.before(), change.afterB()));
        counted++;
      }
    }
    return new SettlementPreview((String) competition.get("title"), type, status, total, completed,
        ((Number) counts.get("byes")).intValue(), counted, champions.stream().findFirst().orElse(null),
        groups, List.copyOf(deltas.values()), blockers);
  }

  public record RatingEstimate(UUID userId, String name, Integer before, Integer after) {}
  public record SettlementPreview(String title, String type, String status, int total, int completed, int byes,
      int ratedMatches, String champion, List<GroupStandingsService.GroupView> groups, List<RatingEstimate> ratings, List<String> blockers) {}

  @Transactional
  public void finalizeCompetition(UUID operator, UUID competitionId) {
    authorization.require(operator, Permission.COMPETITION_FINALIZE);
    var competition = competition("select competition_type,status from competitions where id=? and organization_id=? for update", competitionId);
    var prior = jdbc.queryForList("select status from rating_settlements where competition_id=?", competitionId);
    if (!prior.isEmpty() && "COMPLETED".equals(prior.getFirst().get("status"))
        && "FINISHED".equals(competition.get("status"))) return;
    if (!"RESULT_CONFIRMING".equals(competition.get("status"))) {
      throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_INVALID_STATE", "competition must be in result confirmation");
    }
    if (!prior.isEmpty() && "COMPLETED".equals(prior.getFirst().get("status"))) return;
    standings.requireResolved(competitionId);
    UUID settlementId;
    if (prior.isEmpty()) {
      settlementId = UUID.randomUUID();
      jdbc.update("insert into rating_settlements(id,competition_id,rule_version,status) values(?,?,?,?)", settlementId, competitionId, "V1", "PROCESSING");
    } else {
      settlementId = jdbc.queryForObject("select id from rating_settlements where competition_id=?", UUID.class, competitionId);
      jdbc.update("update rating_settlements set status='PROCESSING' where id=?", settlementId);
    }
    if ("RATED".equals(competition.get("competition_type"))) {
      var scope = OrganizationScope.current();
      var membershipTable = scope.legacy() ? "memberships" : "org_memberships";
      var activeFilter = scope.legacy() ? "m.status='ACTIVE'" : "m.left_at is null and m.organization_id=?";
      jdbc.queryForList("""
          select m.user_id from %s m where %s and exists (
            select 1 from matches x where x.competition_id=? and x.status='COMPLETED'
              and x.rating_eligible and x.result_type in ('NORMAL','RETIREMENT')
              and m.user_id in (x.player_a_user_id,x.player_b_user_id))
          order by m.user_id for share of m
          """.formatted(membershipTable,activeFilter), UUID.class,
          scope.legacy() ? new Object[]{competitionId} : new Object[]{scope.id(),competitionId});
      jdbc.queryForList("""
          select r.user_id from rating_accounts r where r.organization_id=? and exists (
            select 1 from matches x where x.competition_id=? and x.status='COMPLETED'
              and x.rating_eligible and x.result_type in ('NORMAL','RETIREMENT')
              and r.user_id in (x.player_a_user_id,x.player_b_user_id))
          order by r.user_id for update of r
          """, UUID.class, scope.id(), competitionId);
      var matches = jdbc.queryForList(MATCH_QUERY, competitionId);
      for (var match : matches) settleMatch(settlementId, competitionId, match);
    }
    int claimed = jdbc.update("update rating_settlements set status='COMPLETED',completed_at=current_timestamp,finalized_at=current_timestamp where id=? and status='PROCESSING'", settlementId);
    if (claimed == 0) throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_ALREADY_FINALIZED", "competition already finalized");
    jdbc.update("update competitions set status=?,updated_at=now(),version=version+1 where id=?",
        CompetitionStateMachine.next(CompetitionStatus.RESULT_CONFIRMING, "finalize").name(), competitionId);
    jdbc.update("""
        insert into notifications(id,organization_id,user_id,notification_type,title,content,related_type,related_id)
        select gen_random_uuid(),?,user_id,'COMPETITION_RESULT','赛事结果已确认','请查看最终赛果与个人积分记录。','COMPETITION',competition_id
        from competition_entries where competition_id=? and status='APPROVED'
        """, OrganizationScope.current().id(), competitionId);
    jdbc.update("""
        insert into audit_logs(id,operator_user_id,action,target_type,target_id,before_json,after_json)
        values (?,?,'COMPETITION_FINALIZED','COMPETITION',?,jsonb_build_object('status','RESULT_CONFIRMING'),
            jsonb_build_object('status','FINISHED','settlementId',cast(? as uuid),'competitionType',cast(? as text)))
        """, UUID.randomUUID(), operator, competitionId, settlementId, competition.get("competition_type"));
  }

  private void settleMatch(UUID settlementId, UUID competitionId, Map<String,Object> match) {
    UUID matchId=(UUID)match.get("id"), a=(UUID)match.get("player_a_user_id"), b=(UUID)match.get("player_b_user_id"), winner=(UUID)match.get("winner_user_id");
    int stageOrder=((Number)match.get("stage_order")).intValue(), roundNumber=((Number)match.get("round_number")).intValue(), matchNumber=((Number)match.get("match_number")).intValue();
    if (!active(a) || !active(b)) return;
    if (!jdbc.queryForList("select id from rating_ledger where match_id=? and source_type='MATCH'", matchId).isEmpty()) return;
    var accounts = lockedAccounts(a, b);
    int ar=((Number)accounts.get(a).get("current_rating")).intValue(), br=((Number)accounts.get(b).get("current_rating")).intValue();
    boolean aWon = winner.equals(a);
    RatingChange change=RatingCalculator.calculate(ar,br,aWon?Winner.A:Winner.B);
    updateAccount(a,change.afterA(),aWon); updateAccount(b,change.afterB(),!aWon);
    ledger(settlementId,competitionId,matchId,a,b,ar,change.deltaA(),change.afterA(),aWon?"WIN":"LOSS",stageOrder,roundNumber,matchNumber);
    ledger(settlementId,competitionId,matchId,b,a,br,change.deltaB(),change.afterB(),aWon?"LOSS":"WIN",stageOrder,roundNumber,matchNumber);
  }
  private boolean active(UUID user) { return Boolean.TRUE.equals(jdbc.queryForObject("""
      select exists(select 1 from competition_active_members where organization_id=? and user_id=?)
      """,Boolean.class,OrganizationScope.current().id(),user)); }
  private Map<UUID,Map<String,Object>> lockedAccounts(UUID a, UUID b) {
    var ids = new ArrayList<>(List.of(a, b));
    ids.sort(Comparator.comparing(UUID::toString));
    var rows = jdbc.queryForList("select user_id,current_rating from rating_accounts where organization_id=? and user_id in (?,?) order by user_id for update", OrganizationScope.current().id(),ids.get(0), ids.get(1));
    if (rows.size() != 2) throw new BusinessException(HttpStatus.NOT_FOUND, "RATING_ACCOUNT_NOT_FOUND", "rating account not found");
    Map<UUID,Map<String,Object>> byUser = new HashMap<>();
    for (var row : rows) byUser.put((UUID) row.get("user_id"), row);
    return byUser;
  }
  private void updateAccount(UUID user,int rating,boolean won) { jdbc.update("update rating_accounts set current_rating=?,highest_rating=greatest(highest_rating,?),rated_matches=rated_matches+1,wins=wins+?,losses=losses+?,version=version+1,updated_at=current_timestamp where user_id=? and organization_id=?",rating,rating,won?1:0,won?0:1,user,OrganizationScope.current().id()); }
  private void ledger(UUID settlement,UUID competition,UUID match,UUID user,UUID opponent,int before,int delta,int after,String result,int stageOrder,int roundNumber,int matchNumber) { jdbc.update("insert into rating_ledger(id,organization_id,user_id,source_type,source_id,competition_id,match_id,opponent_user_id,rating_before,rating_delta,rating_after,result,rule_version,settlement_id,stage_order,round_number,match_number) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),OrganizationScope.current().id(),user,"MATCH",match,competition,match,opponent,before,delta,after,result,"V1",settlement,stageOrder,roundNumber,matchNumber); }
  private Map<String,Object> competition(String sql,UUID id) {
    return jdbc.queryForList(sql,id,OrganizationScope.current().id()).stream().findFirst().orElseThrow(
        () -> new BusinessException(HttpStatus.NOT_FOUND,"COMPETITION_NOT_FOUND","当前组织内没有此赛事"));
  }
}
