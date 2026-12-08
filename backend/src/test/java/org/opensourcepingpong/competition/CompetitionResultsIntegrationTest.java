package org.opensourcepingpong.competition;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CompetitionResultsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test void previewDoesNotSettleAndMatchesFinalRatingsForAnUnchangedSnapshot() throws Exception {
        var manager = authentication(user(RoleCode.PRESIDENT));
        UUID a=participant(), b=participant();
        member(a,1400); member(b,1400);
        UUID competition=tournament(a,"SINGLE_ELIMINATION","RATED","RESULT_CONFIRMING");
        finalResult(match(competition,stage(competition,"KNOCKOUT"),null,a,b,1,1),a,b,"NORMAL",true);
        String preview="/api/v1/admin/competitions/{id}/result-preview";
        mvc.perform(get(preview,competition).with(authentication(user(RoleCode.NONE)))).andExpect(status().isForbidden());
        mvc.perform(get(preview,competition).with(manager)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.ratedMatches").value(1)).andExpect(jsonPath("$.data.blockers").isEmpty())
            .andExpect(jsonPath("$.data.ratings[0].before").value(1400)).andExpect(jsonPath("$.data.ratings[0].after").value(1408))
            .andExpect(jsonPath("$.data.ratings[1].after").value(1392));
        assertEquals(1400,jdbc.queryForObject("select current_rating from rating_accounts where user_id=?",Integer.class,a));
        assertEquals(0,jdbc.queryForObject("select count(*) from rating_settlements where competition_id=?",Integer.class,competition));
        mvc.perform(post("/api/v1/admin/competitions/{id}/finalize",competition).with(manager)).andExpect(status().isOk());
        assertEquals(1408,jdbc.queryForObject("select current_rating from rating_accounts where user_id=?",Integer.class,a));
        assertEquals(1392,jdbc.queryForObject("select current_rating from rating_accounts where user_id=?",Integer.class,b));
    }

    @Test void preConfirmationCorrectionUpdatesAnUnstartedNextSlotButNeverReopensResults() throws Exception {
        var manager = authentication(user(RoleCode.PRESIDENT));
        UUID a=participant(),b=participant(),c=participant();
        UUID competition=tournament(a,"SINGLE_ELIMINATION","DAILY","RUNNING"), stage=stage(competition,"KNOCKOUT");
        UUID first=match(competition,stage,null,a,b,1,1), next=match(competition,stage,null,a,c,2,1);
        jdbc.update("update matches set next_match_id=?, winner_to_slot='A' where id=?",next,first);
        finalResult(first,a,b,"NORMAL",true);
        String endpoint="/api/v1/admin/matches/{id}/correct-score";
        String changedWinner="{\"version\":0,\"reason\":\"核对记分表\",\"games\":[{\"a\":9,\"b\":11},{\"a\":8,\"b\":11}]}";
        mvc.perform(put(endpoint,first).with(authentication(user(RoleCode.NONE))).contentType(MediaType.APPLICATION_JSON).content(changedWinner)).andExpect(status().isForbidden());
        mvc.perform(put(endpoint,first).with(manager).contentType(MediaType.APPLICATION_JSON).content(changedWinner)).andExpect(status().isOk());
        assertEquals(b,jdbc.queryForObject("select player_a_user_id from matches where id=?",UUID.class,next));
        assertEquals(1,jdbc.queryForObject("select count(*) from audit_logs where target_id=? and action='MATCH_SCORE_CORRECTED'",Integer.class,first));
        jdbc.update("update matches set status='PLAYING' where id=?",next);
        String reverse="{\"version\":1,\"reason\":\"再次核对\",\"games\":[{\"a\":11,\"b\":9},{\"a\":11,\"b\":8}]}";
        mvc.perform(put(endpoint,first).with(manager).contentType(MediaType.APPLICATION_JSON).content(reverse))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MATCH_CORRECTION_DOWNSTREAM_STARTED"));
        jdbc.update("update competitions set status='FINISHED' where id=?",competition);
        mvc.perform(put(endpoint,first).with(manager).contentType(MediaType.APPLICATION_JSON).content(reverse)).andExpect(status().isConflict());
    }

    @Test void walkoverAdvancesWinnerAndRetirementRespectsVersionAndReason() throws Exception {
        var manager = authentication(user(RoleCode.PRESIDENT));
        var ordinary = authentication(user(RoleCode.NONE));
        UUID a = participant();
        UUID b = participant(), c=participant();
        UUID operator = participant();
        UUID competition = tournament(operator, "SINGLE_ELIMINATION", "RATED", "RUNNING");
        UUID stage = stage(competition, "KNOCKOUT");
        UUID next = match(competition, stage, null, null, c, 2, 1);
        UUID first = match(competition, stage, null, a, b, 1, 1);
        jdbc.update("update matches set next_match_id=?,winner_to_slot='A' where id=?",next,first);

        mvc.perform(post("/api/v1/admin/matches/{id}/walkover",first).with(ordinary).contentType(MediaType.APPLICATION_JSON)
            .content(special(b,0,true,"[]"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/matches/{id}/retirement",first).with(manager).contentType(MediaType.APPLICATION_JSON)
            .content(special(b,0,null,"[]"))).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/admin/matches/{id}/walkover",first).with(manager).contentType(MediaType.APPLICATION_JSON)
            .content(special(b,1,true,"[]"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MATCH_VERSION_CONFLICT"));
        mvc.perform(post("/api/v1/admin/matches/{id}/walkover",first).with(manager).contentType(MediaType.APPLICATION_JSON)
            .content(special(b,0,true,"[]"))).andExpect(status().isOk());
        assertEquals(a,jdbc.queryForObject("select player_a_user_id from matches where id=?",UUID.class,next));
        assertFalse(Boolean.TRUE.equals(jdbc.queryForObject("select rating_eligible from matches where id=?",Boolean.class,first)));
        mvc.perform(get("/api/v1/matches/{id}",first)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.result_type").value("WALKOVER")).andExpect(jsonPath("$.data.result_reason").doesNotExist());

        mvc.perform(post("/api/v1/admin/matches/{id}/start",next).with(manager)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/admin/matches/{id}/retirement",next).with(manager).contentType(MediaType.APPLICATION_JSON)
            .content(special(a,2,false,"[{\"a\":11,\"b\":9}]"))).andExpect(status().isOk());
        assertEquals(c,jdbc.queryForObject("select winner_user_id from matches where id=?",UUID.class,next));
        assertEquals(1,jdbc.queryForObject("select count(*) from match_games where match_id=?",Integer.class,next));
        assertEquals(2,jdbc.queryForObject("select count(*) from audit_logs where action='MATCH_SPECIAL_RESULT' and target_id in (?,?)",Integer.class,first,next));
        assertFalse(Boolean.TRUE.equals(jdbc.queryForObject("select rating_eligible from matches where id=?",Boolean.class,next)));
    }

    @Test void unresolvedCycleCanOnlyBeDecidedByManagerBeforeFinish() throws Exception {
        var manager = authentication(user(RoleCode.PRESIDENT));
        var ordinary = authentication(user(RoleCode.NONE));
        UUID a=participant(), b=participant(), c=participant();
        UUID competition=tournament(a,"ROUND_ROBIN","DAILY","RESULT_CONFIRMING");
        UUID stage=stage(competition,"GROUP");
        UUID group=UUID.randomUUID();
        jdbc.update("insert into competition_groups(id,stage_id,name,group_order) values (?,?,'A组',1)",group,stage);
        for (UUID member : List.of(a,b,c)) jdbc.update("insert into competition_group_members(id,group_id,user_id) values (?,?,?)",UUID.randomUUID(),group,member);
        result(match(competition,stage,group,a,b,1,1),a);
        result(match(competition,stage,group,b,c,2,2),b);
        result(match(competition,stage,group,c,a,3,3),c);
        var endpoint="/api/v1/competitions/{id}/group-standings";
        mvc.perform(get(endpoint,competition)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].rows[0].rank").value(1))
            .andExpect(jsonPath("$.data[0].rows[1].rank").value(1))
            .andExpect(jsonPath("$.data[0].rows[2].tieStatus").value("TIE_UNRESOLVED"));
        mvc.perform(post("/api/v1/admin/competitions/{id}/finalize",competition).with(manager))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("GROUP_RESULTS_INCOMPLETE"));
        var decision="/api/v1/admin/competitions/{id}/groups/{group}/tie-break";
        String form = "{\"orderedUserIds\":[\"%s\",\"%s\",\"%s\"],\"reason\":\"裁判现场复核\"}".formatted(c,a,b);
        mvc.perform(put(decision,competition,group).with(ordinary).contentType(MediaType.APPLICATION_JSON).content(form)).andExpect(status().isForbidden());
        mvc.perform(put(decision,competition,group).with(manager).contentType(MediaType.APPLICATION_JSON).content(form)).andExpect(status().isOk());
        mvc.perform(get(endpoint,competition)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].rows[0].userId").value(c.toString()))
            .andExpect(jsonPath("$.data[0].rows[0].tieStatus").value("MANUAL"))
            .andExpect(jsonPath("$.data[0].rows[2].rank").value(3));
        mvc.perform(post("/api/v1/admin/competitions/{id}/finalize",competition).with(manager)).andExpect(status().isOk());
        mvc.perform(put(decision,competition,group).with(manager).contentType(MediaType.APPLICATION_JSON).content(form)).andExpect(status().isConflict());
        assertEquals(1,jdbc.queryForObject("select count(*) from audit_logs where target_id=? and action='GROUP_TIE_DECIDED'",Integer.class,group));
    }

    @Test void finalizeAuditsOnceAndPreservesWinsAtRatingFloor() throws Exception {
        var manager = authentication(user(RoleCode.PRESIDENT));
        UUID a=participant(),b=participant(),c=participant(),d=participant();
        member(a,400); member(b,400); member(c,1400); member(d,1400);
        UUID competition=tournament(a,"SINGLE_ELIMINATION","RATED","RESULT_CONFIRMING");
        UUID stage=stage(competition,"KNOCKOUT");
        UUID normal=match(competition,stage,null,a,b,1,1);
        UUID excluded=match(competition,stage,null,c,d,1,2);
        UUID eligible=match(competition,stage,null,c,d,2,1);
        finalResult(normal,a,b,"NORMAL",true);
        finalResult(excluded,c,d,"RETIREMENT",false);
        finalResult(eligible,c,d,"RETIREMENT",true);
        for (int i=0;i<10;i++) mvc.perform(post("/api/v1/admin/competitions/{id}/finalize",competition).with(manager))
            .andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("select wins from rating_accounts where user_id=?",Integer.class,a));
        assertEquals("WIN",jdbc.queryForObject("select result from rating_ledger where match_id=? and user_id=?",String.class,normal,a));
        assertEquals(400,jdbc.queryForObject("select current_rating from rating_accounts where user_id=?",Integer.class,a));
        assertEquals(1408,jdbc.queryForObject("select current_rating from rating_accounts where user_id=?",Integer.class,c));
        assertEquals(0,jdbc.queryForObject("select count(*) from rating_ledger where match_id=?",Integer.class,excluded));
        assertEquals(2,jdbc.queryForObject("select count(*) from rating_ledger where match_id=?",Integer.class,eligible));
        assertEquals(1,jdbc.queryForObject("select count(*) from audit_logs where target_id=? and action='COMPETITION_FINALIZED'",Integer.class,competition));
    }

    @Test void examCollectsIdentityPrivatelyAndOnlyAuthorizedUsersCanExportFinishedWorkbook() throws Exception {
        var owner = user(RoleCode.PRESIDENT);
        UUID ownerId = ((AuthPrincipal) owner.getPrincipal()).userId();
        var player = user(RoleCode.NONE);
        UUID a = ((AuthPrincipal) player.getPrincipal()).userId(), b = participant();
        UUID competition = tournament(ownerId,"SINGLE_ELIMINATION","EXAM","REGISTRATION");
        String join = "/api/v1/competitions/{id}/entries";
        String export = "/api/v1/admin/competitions/{id}/exam-results";
        mvc.perform(post(join,competition).with(authentication(player))).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("EXAM_IDENTITY_REQUIRED"));
        mvc.perform(post(join,competition).with(authentication(player)).contentType(MediaType.APPLICATION_JSON)
            .content("{\"realName\":\"=测试姓名 & 名字\",\"studentNumber\":\"000007\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/competitions/{id}/entries/me",competition).with(authentication(player)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.exam_student_number").doesNotExist());
        mvc.perform(get(export,competition).with(authentication(owner))).andExpect(status().isConflict());

        jdbc.update("insert into competition_entries(id,competition_id,user_id,status,registered_at,exam_real_name,exam_student_number) values(?,?,?,'APPROVED',now(),'测试选手乙','000008')",
            UUID.randomUUID(),competition,b);
        UUID finalMatch = match(competition,stage(competition,"KNOCKOUT"),null,a,b,1,1);
        finalResult(finalMatch,a,b,"NORMAL",true);
        jdbc.update("update competitions set status='FINISHED' where id=?",competition);
        mvc.perform(get(export,competition)).andExpect(status().isUnauthorized());
        mvc.perform(get(export,competition).with(authentication(player))).andExpect(status().isForbidden());
        mvc.perform(get(export,competition).with(authentication(user(RoleCode.MINISTER)))).andExpect(status().isForbidden());
        var response = mvc.perform(get(export,competition).with(authentication(user(RoleCode.ADVISOR)))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
        Map<String,String> parts = new HashMap<>();
        try(var zip = new ZipInputStream(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            for(var item = zip.getNextEntry(); item != null; item = zip.getNextEntry()) {
                parts.put(item.getName(),new String(zip.readAllBytes(),StandardCharsets.UTF_8));
            }
        }
        assertEquals(6,parts.size());
        assertTrue(parts.get("xl/worksheets/sheet1.xml").contains("000007"));
        assertTrue(parts.get("xl/worksheets/sheet1.xml").contains("=测试姓名 &amp; 名字"));
        assertFalse(parts.get("xl/worksheets/sheet1.xml").contains("<f>"));
        assertTrue(parts.get("xl/worksheets/sheet2.xml").contains("正常完赛"));
        assertEquals(1,jdbc.queryForObject("select count(*) from audit_logs where target_id=? and action='EXAM_RESULTS_EXPORTED'",Integer.class,competition));
    }

    @Test void publicScheduleAndBracketDistinguishByeFromPendingSlotsAndOnlyShareNicknames() throws Exception {
        UUID a=participant(), b=participant();
        jdbc.update("update user_profiles set nickname=?,real_name=? where user_id=?", "公开昵称", "私密资料姓名", a);
        UUID competition=tournament(a,"SINGLE_ELIMINATION","EXAM","READY");
        UUID stage=stage(competition,"KNOCKOUT");
        UUID bye=match(competition,stage,null,a,null,1,1);
        UUID next=match(competition,stage,null,null,b,2,1);
        finalResult(bye,a,null,"BYE",false);
        jdbc.update("update matches set next_match_id=?,winner_to_slot='A' where id=?",next,bye);
        jdbc.update("insert into competition_entries(id,competition_id,user_id,status,registered_at,exam_real_name,exam_student_number) values(?,?,?,'APPROVED',now(),'考试实名','009902')",
            UUID.randomUUID(),competition,a);
        for (String kind : List.of("schedule","bracket")) {
            String route="/api/v1/competitions/{id}/"+kind;
            String body=mvc.perform(get(route,competition)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].player_a_name").value("公开昵称"))
                .andExpect(jsonPath("$.data[0].player_b_name").doesNotExist())
                .andExpect(jsonPath("$.data[0].result_type").value("BYE"))
                .andExpect(jsonPath("$.data[0].next_match_id").value(next.toString()))
                .andExpect(jsonPath("$.data[1].player_a_user_id").doesNotExist())
                .andExpect(jsonPath("$.data[1].player_b_name").value("测试选手"))
                .andExpect(jsonPath("$.data[1].result_type").doesNotExist()).andReturn().getResponse().getContentAsString();
            for (String privateValue : List.of("私密资料姓名","考试实名","009902")) assertFalse(body.contains(privateValue));
        }
        jdbc.update("update competitions set status='DRAFT' where id=?",competition);
        for (String kind : List.of("schedule","bracket")) {
            mvc.perform(get("/api/v1/competitions/{id}/"+kind,competition)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        }
    }

    private void member(UUID user, int rating) {
        jdbc.update("insert into memberships(id,user_id,member_number,status,joined_at) values(?,?,?,'ACTIVE',now())",
            UUID.randomUUID(),user,"QA-"+user.toString().substring(0,12));
        jdbc.update("insert into rating_accounts(user_id,current_rating,highest_rating) values(?,?,?)",user,rating,rating);
    }

    private void finalResult(UUID match, UUID winner, UUID loser, String type, boolean eligible) {
        jdbc.update("""
            update matches set status='COMPLETED',result_type=?,winner_user_id=?,loser_user_id=?,rating_eligible=? where id=?
            """,type,winner,loser,eligible,match);
    }

    private String special(UUID loser,long version,Boolean eligible,String games) {
        return "{\"version\":%d,\"loserUserId\":\"%s\",\"reason\":\"现场记录\",\"ratingEligible\":%s,\"games\":%s}"
            .formatted(version,loser,eligible,games);
    }
    private UUID participant(){ return ((AuthPrincipal) user(RoleCode.NONE).getPrincipal()).userId(); }
    private enum RoleCode { NONE, MINISTER, PRESIDENT, ADVISOR }
    private UsernamePasswordAuthenticationToken user(RoleCode role) {
        UUID id=UUID.randomUUID();
        String account="qa_res_"+id.toString().substring(0,8);
        jdbc.update("insert into users(id,account,password_hash,status) values (?,?,?,'NORMAL')",id,account,"unused");
        jdbc.update("insert into user_profiles(user_id,nickname) values (?,?)",id,"测试选手");
        if (role!=RoleCode.NONE) jdbc.update("""
            insert into user_organization_roles(id,user_id,role_id,granted_by,granted_at)
            select ?,?,id,?,now() from organization_roles where code=?
            """,UUID.randomUUID(),id,id,role.name());
        return new UsernamePasswordAuthenticationToken(new AuthPrincipal(id,account),null,List.of());
    }
    private UUID tournament(UUID operator,String format,String type,String status) {
        UUID id=UUID.randomUUID();
        jdbc.update("""
            insert into competitions(id,title,competition_type,event_type,format,status,registration_scope,
                registration_requires_review,max_participants,best_of,location,creator_user_id)
            values (?,'结果回归',?,'SINGLES',?,?,'PUBLIC',false,8,3,'体育馆',?)
            """,id,type,format,status,operator);
        return id;
    }
    private UUID stage(UUID competition,String format) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into competition_stages(id,competition_id,name,stage_type,stage_order) values (?,?,'主赛程',?,1)",id,competition,format);
        return id;
    }
    private UUID match(UUID competition, UUID stage, UUID group, UUID a, UUID b, int round, int number) {
        UUID id=UUID.randomUUID();
        jdbc.update("""
            insert into matches(id,competition_id,stage_id,group_id,round_number,match_number,status,best_of,player_a_user_id,player_b_user_id)
            values (?,?,?,?,?,?,'READY',3,?,?)
            """,id,competition,stage,group,round,number,a,b);
        return id;
    }
    private void result(UUID match,UUID winner) {
        jdbc.update("update matches set status='COMPLETED',result_type='NORMAL',winner_user_id=?,player_a_games=2 where id=?",winner,match);
        for (int i=1;i<=2;i++) jdbc.update("""
            insert into match_games(id,match_id,game_number,player_a_score,player_b_score,winner_user_id) values (?,?,?,11,9,?)
            """,UUID.randomUUID(),match,i,winner);
    }
}
