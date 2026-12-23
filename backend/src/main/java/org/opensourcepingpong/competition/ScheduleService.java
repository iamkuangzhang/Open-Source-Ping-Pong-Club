package org.opensourcepingpong.competition;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.opensourcepingpong.competition.algorithm.*;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
public class ScheduleService {
 private static final String KNOCKOUT_READY_FOR_CONFIRMATION = """
     c.status='RUNNING' and c.format='SINGLE_ELIMINATION'
     and exists (select 1 from matches final_match where final_match.competition_id=c.id
       and final_match.group_id is null and final_match.next_match_id is null
       and final_match.status='COMPLETED' and final_match.winner_user_id is not null
       and final_match.result_type in ('NORMAL','WALKOVER','RETIREMENT'))
     and not exists (select 1 from matches pending where pending.competition_id=c.id and pending.status<>'COMPLETED')
     """;
 private final JdbcTemplate jdbc;private final AuthorizationService auth;
 public ScheduleService(JdbcTemplate jdbc,AuthorizationService auth){this.jdbc=jdbc;this.auth=auth;}
 public Map<String,Object> preview(UUID admin,UUID competition,long seed){return preview(admin,competition,seed,1,null);}
 public Map<String,Object> preview(UUID admin,UUID competition,long seed,int groupCount,String method){auth.require(admin,Permission.COMPETITION_MANAGE);var c=one("select format,status from competitions where id=?",competition,"COMPETITION_NOT_FOUND");if(!"ARRANGING".equals(c.get("status")))throw state();List<UUID> users=approved(competition);String format=(String)c.get("format");List<Map<String,Object>> matches=new ArrayList<>();if("SINGLE_ELIMINATION".equals(format)){
  List<UUID> slots=knockoutSlots(competition,users,seed,method);
  int rounds=Integer.numberOfTrailingZeros(slots.size());
  Map<Integer,Map<Integer,Map<String,Object>>> bracket=new HashMap<>();
  for(int round=1;round<=rounds;round++){
    bracket.put(round,new LinkedHashMap<>());
    int count=slots.size()>>round;
    for(int match=1;match<=count;match++){
      Map<String,Object> row=new LinkedHashMap<>();
      row.put("round",round);row.put("match",match);
      row.put("playerA",null);row.put("playerB",null);
      row.put("bye",false);row.put("nextMatch",round<rounds?(match+1)/2:null);
      bracket.get(round).put(match,row);matches.add(row);
    }
  }
  int firstRoundMatches=slots.size()>>1;
  for(int match=1;match<=firstRoundMatches;match++){
    UUID a=slots.get((match-1)*2),b=slots.get((match-1)*2+1);
    Map<String,Object> row=bracket.get(1).get(match);
    row.put("playerA",a);row.put("playerB",b);
    if(a==null||b==null){
      row.put("bye",true);
      if(rounds>1){
        Map<String,Object> next=bracket.get(2).get((match+1)/2);
        next.put(match%2==1?"playerA":"playerB",a!=null?a:b);
      }
    }
  }
  } else {
    var groups = allocateGroups(competition, users, groupCount, method, seed);
    int matchNumber=1;
    for (int g=0; g<groups.size(); g++) {
      var rounds=RoundRobinScheduleGenerator.generate(groups.get(g));
      for(int round=0;round<rounds.size();round++) for(var pair:rounds.get(round)){
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("round",round+1); row.put("match",matchNumber++); row.put("playerA",pair.a()); row.put("playerB",pair.b());
        row.put("group", groupName(g)); matches.add(row);
      }
    }
  }
  return Map.of("format",format,"seed",seed,"participantCount",users.size(),"matches",matches,"fingerprint",fingerprint(matches));
 }
 @Transactional(isolation=Isolation.REPEATABLE_READ) public void arrange(UUID admin,UUID competition,long seed){arrange(admin,competition,seed,1,null,null);}
 @Transactional(isolation=Isolation.REPEATABLE_READ) public void arrange(UUID admin,UUID competition,long seed,int groupCount,String method,String expected){auth.require(admin,Permission.COMPETITION_MANAGE);var c=one("select format,best_of,status from competitions where id=? for update",competition,"COMPETITION_NOT_FOUND");if(!"ARRANGING".equals(c.get("status")))throw state();Integer existingStages=jdbc.queryForObject("select count(*) from competition_stages where competition_id=?",Integer.class,competition);if(existingStages!=null&&existingStages>0)throw state();if(expected!=null&&!expected.equals(preview(admin,competition,seed,groupCount,method).get("fingerprint")))throw new BusinessException(HttpStatus.CONFLICT,"ARRANGEMENT_CHANGED","参赛名单或积分已变化，请重新生成预览");List<UUID> users=approved(competition);UUID stage=UUID.randomUUID();String format=(String)c.get("format");jdbc.update("insert into competition_stages(id,competition_id,name,stage_type,stage_order)values(?,?,?, ?,1)",stage,competition,"主赛程","SINGLE_ELIMINATION".equals(format)?"KNOCKOUT":"GROUP");if("SINGLE_ELIMINATION".equals(format)) knockout(competition,stage,users,seed,method,((Number)c.get("best_of")).intValue());else robin(competition,stage,allocateGroups(competition,users,groupCount,method,seed),((Number)c.get("best_of")).intValue());String ready=CompetitionStateMachine.next(CompetitionStatus.ARRANGING,"ready").name();jdbc.update("update competitions set status=?,arrangement_seed=?,updated_at=? where id=?",ready,seed,Timestamp.from(Instant.now()),competition);}
 private List<UUID> approved(UUID competition){List<UUID> users=jdbc.queryForList("select user_id from competition_entries where competition_id=? and status='APPROVED' order by user_id",UUID.class,competition);if(users.size()<2)throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"COMPETITION_INSUFFICIENT_PARTICIPANTS","参赛人数不足");return users;}
 private void knockout(UUID c,UUID stage,List<UUID> users,long seed,String method,int best){List<UUID> slots=knockoutSlots(c,users,seed,method);try{SingleEliminationBracketGenerator.validate(slots,users.size());}catch(IllegalArgumentException e){throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,"COMPETITION_BRACKET_INVALID","签表校验失败："+e.getMessage());}for(int i=0;i<slots.size();i++)if(slots.get(i)!=null)jdbc.update("update competition_entries set seed_number=? where competition_id=? and user_id=?",i+1,c,slots.get(i));int size=slots.size(),rounds=Integer.numberOfTrailingZeros(size);Map<Integer,List<UUID>> matches=new HashMap<>();for(int round=1;round<=rounds;round++){int count=size>>(round);List<UUID> ids=new ArrayList<>();for(int n=1;n<=count;n++){UUID id=UUID.randomUUID();ids.add(id);jdbc.update("insert into matches(id,competition_id,stage_id,round_number,match_number,status,best_of)values(?,?,?,?,?,'READY',?)",id,c,stage,round,n,best);}matches.put(round,ids);}for(int r=1;r<rounds;r++)for(int i=0;i<matches.get(r).size();i++){UUID next=matches.get(r+1).get(i/2);jdbc.update("update matches set next_match_id=?,winner_to_slot=? where id=?",next,i%2==0?"A":"B",matches.get(r).get(i));}for(int i=0;i<size/2;i++){UUID id=matches.get(1).get(i),a=slots.get(i*2),b=slots.get(i*2+1);jdbc.update("update matches set player_a_user_id=?,player_b_user_id=? where id=?",a,b,id);if(a==null||b==null){UUID winner=a!=null?a:b;jdbc.update("update matches set status='COMPLETED',result_type='BYE',winner_user_id=?,completed_at=? where id=?",winner,Timestamp.from(Instant.now()),id);if(winner!=null)advance(id,winner);}}}
 private void robin(UUID c,UUID stage,List<List<UUID>> groups,int best) {
   int num=1;
   for (int g=0; g<groups.size(); g++) {
     var users = groups.get(g);
     UUID group=UUID.randomUUID();
     jdbc.update("insert into competition_groups(id,stage_id,name,group_order)values(?,?,?,?)",group,stage,groupName(g),g+1);
     for(int i=0;i<users.size();i++) jdbc.update("insert into competition_group_members(id,group_id,user_id,position)values(?,?,?,?)",UUID.randomUUID(),group,users.get(i),i+1);
     var schedule=RoundRobinScheduleGenerator.generate(users);
     for(int i=0;i<schedule.size();i++) for(var pair:schedule.get(i)) jdbc.update(
         "insert into matches(id,competition_id,stage_id,group_id,round_number,match_number,status,best_of,player_a_user_id,player_b_user_id)values(?,?,?,?,?,?,'READY',?,?,?)",
         UUID.randomUUID(),c,stage,group,i+1,num++,best,pair.a(),pair.b());
   }
 }
 private static String groupName(int index) { return index < 26 ? String.valueOf((char)('A'+index))+"组" : "第 "+(index+1)+" 组"; }
 private List<List<UUID>> allocateGroups(UUID competition,List<UUID> users,int groups,String method,long seed) {
   if(groups<1||groups>users.size()/2||groups>32)
     throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"INVALID_GROUP_COUNT","每组至少需要 2 名选手，最多 32 组");
   if((users.size()+groups-1)/groups>16)
     throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"GROUP_TOO_LARGE","每组至多 16 人，请增加组数");
   if("RATING_BALANCED".equals(method))return RatingBalancedGroupAllocator.allocate(users,activeRatings(competition),groups);
   if(method==null&&groups==1)return List.of(users);
   if(method!=null&&!"RANDOM".equals(method))throw invalidMethod();
   return RandomGroupAllocator.allocate(users,groups,seed);
 }
 private List<UUID> knockoutSlots(UUID competition,List<UUID> users,long seed,String method) {
   if(method==null||"RANDOM".equals(method))return SingleEliminationBracketGenerator.arrange(users,seed);
   if(!"RATING_SEEDED".equals(method))throw invalidMethod();
   var ratings=activeRatings(competition);
   var order=new ArrayList<>(users);
   order.sort(Comparator.<UUID,Integer>comparing(ratings::get,Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(UUID::toString));
   int size=SingleEliminationBracketGenerator.bracketSize(users.size());
   return SingleEliminationBracketGenerator.seedPositions(size).stream().map(i->i<=order.size()?order.get(i-1):null).toList();
 }
 private Map<UUID,Integer> activeRatings(UUID competition) {
   var result=new HashMap<UUID,Integer>();
   jdbc.query("""
       select e.user_id,r.current_rating from competition_entries e join competitions c on c.id=e.competition_id
       join competition_active_members m on m.user_id=e.user_id and m.organization_id=c.organization_id
       join rating_accounts r on r.user_id=e.user_id and r.organization_id=c.organization_id
       where e.competition_id=? and e.status='APPROVED'
       """,rs->{result.put(rs.getObject("user_id",UUID.class),rs.getInt("current_rating"));},competition);
   return result;
 }
 private static BusinessException invalidMethod() { return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"INVALID_ARRANGEMENT_METHOD","所选编排方式不适用于当前赛制"); }
 private static String fingerprint(List<Map<String,Object>> matches) {
   try {
     var sha=java.security.MessageDigest.getInstance("SHA-256");
     return java.util.HexFormat.of().formatHex(sha.digest(matches.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
   } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
 }
 @Transactional public void start(UUID admin, UUID competition) {
  auth.require(admin, Permission.COMPETITION_MANAGE);
  var row = one("select status from competitions where id=? for update", competition, "COMPETITION_NOT_FOUND");
  saveStatus(competition, row, "start");
 }
 @Transactional public void confirming(UUID admin, UUID competition) {
  auth.require(admin, Permission.COMPETITION_FINALIZE);
  var row = one("select status from competitions where id=? for update", competition, "COMPETITION_NOT_FOUND");
  if ("RESULT_CONFIRMING".equals(row.get("status"))) return;
  var counts = jdbc.queryForMap("""
      select count(*) total, count(*) filter (where status<>'COMPLETED') pending from matches where competition_id=?
      """, competition);
  if (((Number) counts.get("total")).longValue() == 0 || ((Number) counts.get("pending")).longValue() > 0) {
   throw new BusinessException(HttpStatus.CONFLICT, "COMPETITION_MATCHES_INCOMPLETE", "请先完成全部场次");
  }
  saveStatus(competition, row, "confirm");
 }

 // Catch events completed before this version was started; never write rating data here.
 @Scheduled(initialDelayString="${app.competitions.completion-scan-ms:5000}",
     fixedDelayString="${app.competitions.completion-scan-ms:5000}")
 @Transactional
 public int confirmCompletedKnockouts() {
  return jdbc.update("""
      with completed as (select c.id from competitions c where %s
          order by c.id limit 100 for update of c skip locked)
      update competitions c set status='RESULT_CONFIRMING',updated_at=now(),version=c.version+1
      from completed where c.id=completed.id and c.status='RUNNING'
      """.formatted(KNOCKOUT_READY_FOR_CONFIRMATION));
 }
 private void saveStatus(UUID competition, Map<String,Object> row, String action) {
  jdbc.update("update competitions set status=?,updated_at=now(),version=version+1 where id=?",
      CompetitionStateMachine.next(CompetitionStatus.valueOf((String)row.get("status")),action).name(), competition);
 }
 @Transactional public void advance(UUID match,UUID winner){
  var source=one("select competition_id,status,winner_user_id,next_match_id,winner_to_slot from matches where id=?",match,"MATCH_NOT_FOUND");
  if(!"COMPLETED".equals(source.get("status"))||!winner.equals(source.get("winner_user_id")))throw advancementConflict();
  if(source.get("next_match_id")==null){
   jdbc.update("update competitions c set status='RESULT_CONFIRMING',updated_at=now(),version=c.version+1 where c.id=? and "
       + KNOCKOUT_READY_FOR_CONFIRMATION,source.get("competition_id"));
   return;
  }
  UUID next=(UUID)source.get("next_match_id");
  String slot=(String)source.get("winner_to_slot");
  if(!"A".equals(slot)&&!"B".equals(slot))throw advancementConflict();
  String column="A".equals(slot)?"player_a_user_id":"player_b_user_id";
  int changed=jdbc.update("update matches set "+column+"=?,version=version+1 where id=? and competition_id=? and status='READY' and "+column+" is null",winner,next,source.get("competition_id"));
  if(changed==1)return;
  var target=one("select competition_id,"+column+" from matches where id=?",next,"MATCH_NOT_FOUND");
  if(!source.get("competition_id").equals(target.get("competition_id"))||!winner.equals(target.get(column)))throw advancementConflict();
 }
 private static BusinessException advancementConflict(){return new BusinessException(HttpStatus.CONFLICT,"MATCH_ADVANCEMENT_CONFLICT","下一场参赛席位已被占用或晋级关系无效");}
 private Map<String,Object> one(String sql,Object id,String code){var r=jdbc.queryForList(sql,id);if(r.isEmpty())throw new BusinessException(HttpStatus.NOT_FOUND,code,"资源不存在");return r.getFirst();}private static BusinessException state(){return new BusinessException(HttpStatus.CONFLICT,"COMPETITION_INVALID_STATE","比赛状态错误");}
}
