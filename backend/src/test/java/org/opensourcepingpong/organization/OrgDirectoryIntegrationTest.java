package org.opensourcepingpong.organization;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.auth.JwtService;
import org.opensourcepingpong.rating.RatingLedgerReplayService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class OrgDirectoryIntegrationTest {
    private static final String ROOT="/api/v1/organizations";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;
    @Autowired RatingLedgerReplayService ledger;

    @Test
    void existingBusinessRequiresLoginAndTheOriginalOrganizationMembership() throws Exception {
        String legacy = "d135e4b4-0a80-46d1-84e9-3db2a2d14501";
        var legacyMember=user(); var ordinary=user();
        jdbc.update("insert into memberships(id,user_id,member_number,status,joined_at) values(?,?,?,'ACTIVE',now())",
            UUID.randomUUID(),legacyMember.id,legacyMember.account);
        var newOrg=create(ordinary,"新俱乐部","四川省 · 成都市");
        String newId=newOrg.substring(ROOT.length()+1);
        var randomId=UUID.randomUUID();
        for (String path : new String[]{"competitions","competitions/"+randomId,"matches/"+randomId,
            "play-posts","announcements","market-posts","forum/posts","ratings/leaderboard",
            "public/market-images/"+randomId, "public/avatars/"+randomId, "notifications","users/me/activity/posts"}) {
            rejectsUnauthenticated(get("/api/v1/"+path));
            request(ordinary,get("/api/v1/"+path).header("X-Organization-Id",legacy),null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ORGANIZATION_ACCESS_REQUIRED"));
            request(legacyMember,get("/api/v1/"+path).header("X-Organization-Id",newId),null)
                .andExpect(status().isForbidden());
        }
        request(legacyMember,get("/api/v1/competitions"),null).andExpect(status().isForbidden());
        request(legacyMember,get("/api/v1/competitions").header("X-Organization-Id",legacy),null).andExpect(status().isOk());
        request(ordinary,get("/api/v1/users/me").header("X-Organization-Id",newId),null).andExpect(status().isOk());
        request(ordinary,post("/api/v1/play-posts").header("X-Organization-Id",newId),Map.of()).andExpect(status().isBadRequest());
        jdbc.update("update memberships set status='REMOVED' where user_id=?",legacyMember.id);
        request(legacyMember,get("/api/v1/competitions").header("X-Organization-Id",legacy),null)
            .andExpect(status().isForbidden());
    }

    @Test
    void searchAndApplyNeverExposePrivateDataOrDuplicateApplications() throws Exception {
        var owner=user(); var prospect=user();
        String club=create(owner,"城东俱乐部","四川省 · 成都市");
        rejectsUnauthenticated(get(ROOT));
        rejectsUnauthenticated(post(ROOT));
        request(prospect,get(ROOT).param("q","成都"),null).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].name").value("城东俱乐部"))
            .andExpect(jsonPath("$.data.items[0].role").isEmpty());
        for (String keywords : new String[]{"四川 成都","四川省 · 成都市","成都，城东"}) {
            request(prospect,get(ROOT).param("q",keywords),null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].name").value("城东俱乐部"));
        }
        request(prospect,get(ROOT).param("q","广东 成都"),null).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isEmpty());
        request(prospect,get(ROOT).param("q","%"),null).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isEmpty());
        request(prospect,get(ROOT).param("page","0"),null).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        request(prospect,get(club+"/members"),null).andExpect(status().isForbidden());
        request(prospect,post(club+"/applications"),Map.of("reason","没有姓名")).andExpect(status().isBadRequest());
        String id=apply(prospect,club);
        request(prospect,post(club+"/applications"),Map.of("realName","申请球友","reason","重复")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ORG_APPLICATION_PENDING"));
        request(prospect,get(ROOT+"/mine"),null).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].application_status").value("PENDING"))
            .andExpect(jsonPath("$.data[0].reason").doesNotExist()).andExpect(jsonPath("$.data[0].real_name").doesNotExist());
        request(prospect,get(club+"/applications"),null).andExpect(status().isForbidden());
        request(owner,get(club+"/applications"),null).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].real_name").value("申请球友"));
        decide(owner,club,id,false).andExpect(status().isOk());
        request(prospect,get(club),null).andExpect(jsonPath("$.data.application_status").value("REJECTED"));
        assertNotEquals(id,apply(prospect,club));
    }

    @Test
    void applicantCanInspectAndWithdrawOnlyTheirPendingSubmissionAndResubmit() throws Exception {
        var owner=user(); var applicant=user(); var outsider=user();
        String club=create(owner,"撤回回归组","四川省 · 成都市");
        String first=apply(applicant,club);
        request(applicant,get(club),null).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.my_application_id").value(first))
            .andExpect(jsonPath("$.data.my_application_real_name").value("申请球友"));
        request(outsider,get(club),null).andExpect(jsonPath("$.data.my_application_real_name").isEmpty());
        request(applicant,get(ROOT+"/mine"),null).andExpect(jsonPath("$.data[0].my_application_real_name").doesNotExist());
        String withdraw=club+"/applications/"+first+"/withdraw";
        request(outsider,post(withdraw),null).andExpect(status().isNotFound());
        request(applicant,post(withdraw),null).andExpect(status().isOk());
        request(outsider,get(club),null).andExpect(jsonPath("$.data.my_application_reason").isEmpty());
        request(applicant,get(ROOT+"/mine"),null).andExpect(jsonPath("$.data[0].application_status").value("CANCELLED"));
        request(owner,get(club+"/applications"),null).andExpect(jsonPath("$.data").isEmpty());
        decide(owner,club,first,true).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("申请人已撤回这条申请"));
        String second=id(request(applicant,post(club+"/applications"),Map.of("realName","更正的姓名")));
        assertNotEquals(first,second);
        request(applicant,post(withdraw),null).andExpect(status().isConflict());
        request(owner,get(club+"/applications"),null).andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].real_name").value("更正的姓名"));
        decide(owner,club,second,true).andExpect(status().isOk());
        request(applicant,post(club+"/applications/"+second+"/withdraw"),null).andExpect(status().isConflict());
        request(applicant,get(club),null).andExpect(jsonPath("$.data.role").value("MEMBER"));
    }

    @Test
    void retryingCreationUsesOneOrganizationAndTheKeyIsScopedToItsCreator() throws Exception {
        var owner=user(); var other=user();
        var body=Map.of("name","网络重试球友会","kind","CLUB","region","重庆市","creationKey","organization-attempt-12345");
        String created=id(request(owner,post(ROOT),body));
        assertEquals(created,id(request(owner,post(ROOT),body)));
        assertNotEquals(created,id(request(other,post(ROOT),body)));
        request(owner,get(ROOT+"/mine"),null).andExpect(jsonPath("$.data.length()").value(1));
        assertEquals(1,jdbc.queryForObject("select count(*) from org_audit_events where organization_id=? and operation='CREATE'",Integer.class,UUID.fromString(created)));
    }

    @Test
    void validatesProvinceAndCityAndPreservesUnchangedLegacyRegion() throws Exception {
        var owner=user();
        rejectsUnauthenticated(get(ROOT+"/regions"));
        request(owner,get(ROOT+"/regions"),null).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(34))
            .andExpect(jsonPath("$.data[0].name").value("北京市"))
            .andExpect(jsonPath("$.data[0].cities[0]").value("北京市"));
        request(owner,post(ROOT),Map.of("name","新地区测试","kind","CLUB"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ORG_REGION_INVALID"));
        for (String invalid : new String[]{"", "四川省", "成都市", "四川省 · 深圳市", "北京市 · 市辖区"}) {
            request(owner,post(ROOT),Map.of("name","新地区测试","kind","CLUB","region",invalid))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ORG_REGION_INVALID"));
        }
        assertEquals(0,jdbc.queryForObject("select count(*) from org_memberships where user_id=?",Integer.class,owner.id));
        String club=create(owner,"新地区测试","北京市");
        request(owner,get(club),null).andExpect(jsonPath("$.data.region").value("北京市"));
        request(owner,put(club),Map.of("name","新地区测试","kind","CLUB","region","四川省 · 成都市"))
            .andExpect(status().isOk());
        request(owner,get(club),null).andExpect(jsonPath("$.data.region").value("四川省 · 成都市"));
        request(owner,put(club),Map.of("name","新地区测试","kind","CLUB","region","四川省 · 深圳市"))
            .andExpect(status().isBadRequest());
        jdbc.update("update organizations set region='成都 · 高新区' where id=?",UUID.fromString(club.substring(ROOT.length()+1)));
        request(owner,put(club),Map.of("name","只改名字","kind","CLUB","region","成都 · 高新区"))
            .andExpect(status().isOk());
        request(owner,get(club),null).andExpect(jsonPath("$.data.region").value("成都 · 高新区"));
    }

    @Test
    void memberApprovalAndPrivilegesAreLocalToEachOrganization() throws Exception {
        var alice=user(); var bob=user(); var cathy=user();
        String a=create(alice,"组织 A","四川省 · 成都市"), b=create(bob,"组织 B","重庆市");
        String application=apply(alice,b);
        request(alice,get(b+"/applications"),null).andExpect(status().isForbidden());
        decide(alice,a,application,true).andExpect(status().isNotFound());
        decide(alice,b,application,true).andExpect(status().isForbidden());
        decide(bob,b,application,true).andExpect(status().isOk());
        decide(bob,b,application,true).andExpect(status().isConflict());
        request(alice,get(a),null).andExpect(jsonPath("$.data.role").value("PRESIDENT"));
        request(alice,get(b),null).andExpect(jsonPath("$.data.role").value("MEMBER"));
        request(alice,put(b+"/members/"+alice.id+"/role"),Map.of("role","ADMIN")).andExpect(status().isForbidden());
        request(bob,put(b+"/members/"+alice.id+"/role"),Map.of("role","ADMIN")).andExpect(status().isOk());
        decide(alice,b,apply(cathy,b),true).andExpect(status().isOk());
        request(alice,put(b+"/members/"+cathy.id+"/role"),Map.of("role","ADMIN")).andExpect(status().isForbidden());
        request(bob,put(b+"/members/"+cathy.id+"/role"),Map.of("role","ADMIN")).andExpect(status().isOk());
        request(alice,delete(b+"/members/"+cathy.id),null).andExpect(status().isForbidden());
        request(alice,delete(b+"/members/"+bob.id),null).andExpect(status().isForbidden());
        request(bob,put(b+"/members/"+alice.id+"/role"),Map.of("role","MEMBER")).andExpect(status().isOk());
        request(alice,get(b+"/applications"),null).andExpect(status().isForbidden());
        request(bob,delete(b+"/members/"+alice.id),null).andExpect(status().isOk());
        request(alice,get(b+"/members"),null).andExpect(status().isForbidden());
        assertEquals(1,jdbc.queryForObject("""
            select count(*) from org_memberships where organization_id=? and user_id=? and left_at is not null
            """,Integer.class,UUID.fromString(b.substring(ROOT.length()+1)),alice.id));
        decide(bob,b,apply(alice,b),true).andExpect(status().isOk());
        request(alice,get(b),null).andExpect(jsonPath("$.data.role").value("MEMBER"));
    }

    @Test
    void canRunAndSettleANewOrganizationTournamentWithoutChangingAnotherOrganization() throws Exception {
        var owner=user(); var player=user(); var other=user();
        String a=create(owner,"赛事组织 A","四川省 · 成都市"), b=create(other,"赛事组织 B","重庆市");
        decide(owner,a,apply(player,a),true).andExpect(status().isOk());
        decide(other,b,apply(owner,b),true).andExpect(status().isOk());
        decide(other,b,apply(player,b),true).andExpect(status().isOk());
        var now=Instant.now();
        var draft=Map.ofEntries(Map.entry("title","组织 A 单打积分赛"),Map.entry("type","RATED"),
            Map.entry("format","SINGLE_ELIMINATION"),Map.entry("scope","PUBLIC"),Map.entry("review",true),
            Map.entry("maxParticipants",8),Map.entry("bestOf",3),Map.entry("location","测试球馆"),
            Map.entry("registrationStart",now.minusSeconds(120).toString()),Map.entry("registrationEnd",now.plusSeconds(120).toString()),
            Map.entry("startTime",now.plusSeconds(180).toString()));
        String admin="/api/v1/admin/competitions", competitions="/api/v1/competitions";
        scoped(player,a,post(admin),draft).andExpect(status().isForbidden());
        scoped(owner,b,post(admin),draft).andExpect(status().isForbidden());
        String id=id(scoped(owner,a,post(admin),draft)), event=competitions+"/"+id, manage=admin+"/"+id;
        scoped(owner,a,get(manage),null).andExpect(jsonPath("$.data.registration_scope").value("MEMBERS_ONLY"));
        scoped(owner,a,post(manage+"/publish"),null).andExpect(status().isOk());
        scoped(owner,b,get(competitions),null).andExpect(jsonPath("$.data").isEmpty());
        scoped(owner,a,get(competitions),null).andExpect(jsonPath("$.data[0].id").value(id));
        scoped(owner,b,get(event),null).andExpect(status().isNotFound());
        scoped(owner,b,post(event+"/entries"),null).andExpect(status().isNotFound());
        scoped(other,b,post(manage+"/cancel"),null).andExpect(status().isNotFound());
        scoped(other,a,get(event),null).andExpect(status().isForbidden());
        scoped(owner,a,post(event+"/entries"),null).andExpect(status().isOk());
        scoped(player,a,post(event+"/entries"),null).andExpect(status().isOk());
        var entries=data(scoped(owner,a,get(manage+"/entries"),null));
        for (var entry : entries) {
            String approval="/api/v1/admin/competition-entries/"+entry.path("id").asText()+"/approve";
            scoped(other,b,post(approval),null).andExpect(status().isNotFound());
            scoped(owner,a,post(approval),null).andExpect(status().isOk());
        }
        scoped(owner,a,post(manage+"/close-registration"),null).andExpect(status().isOk());
        var preview=data(scoped(owner,a,get(manage+"/arrangement-preview").param("seed","318").param("method","RATING_SEEDED"),null));
        scoped(owner,a,post(manage+"/arrange"),Map.of("seed",318,"method","RATING_SEEDED",
            "fingerprint",preview.path("fingerprint").asText())).andExpect(status().isOk());
        scoped(owner,a,post(manage+"/start"),null).andExpect(status().isOk());
        var match=data(scoped(player,a,get(event+"/schedule"),null)).get(0);
        String matchPath="/api/v1/matches/"+match.path("id").asText();
        boolean playerWonA=player.id.toString().equals(match.path("player_a_user_id").asText());
        var score=Map.of("version",match.path("version").asLong(),"aGames",playerWonA?2:0,"bGames",playerWonA?0:2);
        scoped(player,b,get(matchPath),null).andExpect(status().isNotFound());
        scoped(player,b,put(matchPath+"/score"),score).andExpect(status().isNotFound());
        scoped(player,a,put(matchPath+"/score"),score).andExpect(status().isOk());
        scoped(owner,a,get(event),null).andExpect(jsonPath("$.data.status").value("RESULT_CONFIRMING"));
        scoped(owner,a,get(manage+"/result-preview"),null).andExpect(jsonPath("$.data.ratedMatches").value(1));
        scoped(player,a,post(manage+"/finalize"),null).andExpect(status().isForbidden());
        for (int i=0;i<10;i++) scoped(owner,a,post(manage+"/finalize"),null).andExpect(status().isOk());
        scoped(owner,a,get(event),null).andExpect(jsonPath("$.data.status").value("FINISHED"));
        scoped(player,a,get("/api/v1/ratings/me"),null).andExpect(jsonPath("$.data.current_rating").value(1408));
        scoped(player,b,get("/api/v1/ratings/me"),null).andExpect(jsonPath("$.data.current_rating").value(1400));
        scoped(player,a,get("/api/v1/ratings/me/history"),null).andExpect(jsonPath("$.data.length()").value(2));
        scoped(player,b,get("/api/v1/ratings/me/history"),null).andExpect(jsonPath("$.data.length()").value(1));
        scoped(owner,a,get("/api/v1/ratings/leaderboard"),null)
            .andExpect(jsonPath("$.data.length()").value(2)).andExpect(jsonPath("$.data[0].user_id").value(player.id.toString()));
        scoped(player,b,get("/api/v1/users/me/activity/competitions"),null).andExpect(jsonPath("$.data.items").isEmpty());
        var notifications=data(scoped(player,a,get("/api/v1/notifications"),null));
        assertEquals(2,notifications.size());
        scoped(player,b,post("/api/v1/notifications/"+notifications.get(0).path("id").asText()+"/read"),null)
            .andExpect(status().isNotFound());
        scoped(player,b,get("/api/v1/notifications"),null).andExpect(jsonPath("$.data").isEmpty());
        assertEquals(1408,ledger.rebuildRating(orgId(a),player.id));
        assertEquals(1400,ledger.rebuildRating(orgId(b),player.id));
        request(player,delete(a+"/members/me"),null).andExpect(status().isOk());
        scoped(player,a,get("/api/v1/ratings/me"),null).andExpect(status().isForbidden());
        decide(owner,a,apply(player,a),true).andExpect(status().isOk());
        scoped(player,a,get("/api/v1/ratings/me"),null).andExpect(jsonPath("$.data.current_rating").value(1408));
        scoped(player,a,get("/api/v1/ratings/me/history"),null).andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void fourMemberRoundRobinRunsEveryPairAndFinalizesWithoutChangingRatings() throws Exception {
        var owner=user();
        var players=java.util.List.of(owner,user(),user(),user());
        String org=create(owner,"四人循环验收","四川省 · 成都市");
        for (var player : players.subList(1,4)) decide(owner,org,apply(player,org),true).andExpect(status().isOk());
        var now=Instant.now();
        var draft=Map.ofEntries(Map.entry("title","四人日常循环赛"),Map.entry("type","DAILY"),
            Map.entry("format","ROUND_ROBIN"),Map.entry("scope","MEMBERS_ONLY"),Map.entry("review",false),
            Map.entry("maxParticipants",4),Map.entry("bestOf",3),Map.entry("location","测试球馆"),
            Map.entry("registrationStart",now.minusSeconds(120).toString()),Map.entry("registrationEnd",now.plusSeconds(120).toString()),
            Map.entry("startTime",now.plusSeconds(180).toString()));
        String admin="/api/v1/admin/competitions";
        String id=id(scoped(owner,org,post(admin),draft)), event="/api/v1/competitions/"+id, manage=admin+"/"+id;
        scoped(owner,org,post(manage+"/publish"),null).andExpect(status().isOk());
        for (var player : players) scoped(player,org,post(event+"/entries"),null).andExpect(status().isOk());
        scoped(owner,org,post(manage+"/close-registration"),null).andExpect(status().isOk());
        var preview=data(scoped(owner,org,get(manage+"/arrangement-preview").param("seed","319").param("groupCount","1").param("method","RANDOM"),null));
        scoped(owner,org,post(manage+"/arrange"),Map.of("seed",319,"groupCount",1,"method","RANDOM",
            "fingerprint",preview.path("fingerprint").asText())).andExpect(status().isOk());
        scoped(owner,org,post(manage+"/start"),null).andExpect(status().isOk());
        scoped(owner,org,post(manage+"/enter-result-confirming"),null)
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMPETITION_MATCHES_INCOMPLETE"));
        var schedule=data(scoped(players.getLast(),org,get(event+"/schedule"),null));
        assertEquals(6,schedule.size());
        var roster=players.stream().map(p->p.id.toString()).toList();
        var pairs=new java.util.HashSet<java.util.Set<String>>();
        for(var match : schedule) {
            String playerA=match.path("player_a_user_id").asText(), playerB=match.path("player_b_user_id").asText();
            int a=roster.indexOf(playerA), b=roster.indexOf(playerB);
            assertTrue(a>=0 && b>=0 && a!=b);
            assertTrue(pairs.add(java.util.Set.of(playerA,playerB)));
            String score="/api/v1/matches/"+match.path("id").asText()+"/score";
            scoped(players.get(Math.max(a,b)),org,put(score),Map.of("version",match.path("version").asLong(),
                "aGames",a<b?2:0,"bGames",a<b?0:2)).andExpect(status().isOk());
        }
        var standings=data(scoped(owner,org,get(event+"/group-standings"),null));
        var rows=standings.get(0).path("rows");
        assertEquals(4,rows.size());
        for (int i=0;i<4;i++) {
            assertEquals(roster.get(i),rows.get(i).path("userId").asText());
            assertEquals(i+1,rows.get(i).path("rank").asInt());
        }
        scoped(owner,org,post(manage+"/enter-result-confirming"),null).andExpect(status().isOk());
        scoped(owner,org,get(event),null).andExpect(jsonPath("$.data.status").value("RESULT_CONFIRMING"));
        scoped(owner,org,get(manage+"/result-preview"),null).andExpect(jsonPath("$.data.ratedMatches").value(0));
        scoped(owner,org,post(manage+"/finalize"),null).andExpect(status().isOk());
        scoped(owner,org,get(event),null).andExpect(jsonPath("$.data.status").value("FINISHED"));
        for(var player : players) {
            scoped(player,org,get("/api/v1/ratings/me"),null).andExpect(jsonPath("$.data.current_rating").value(1400));
            scoped(player,org,get("/api/v1/ratings/me/history"),null).andExpect(jsonPath("$.data.length()").value(1));
        }
    }

    @Test
    void sameAccountCanUseCommunityInOneOrgWithoutSharingContentWithItsOtherOrg() throws Exception {
        var owner=user(); var member=user(); var other=user();
        String a=create(owner,"社区 A","四川省 · 成都市"), b=create(other,"社区 B","重庆市");
        decide(owner,a,apply(member,a),true).andExpect(status().isOk());
        decide(other,b,apply(owner,b),true).andExpect(status().isOk());
        decide(other,b,apply(member,b),true).andExpect(status().isOk());
        String api="/api/v1";
        var news=Map.of("title","A 组场地公告","content","仅本组可见","visibility","MEMBERS_ONLY");
        scoped(member,a,post(api+"/admin/announcements"),news).andExpect(status().isForbidden());
        String announcement=id(scoped(owner,a,post(api+"/admin/announcements"),news));
        scoped(member,a,get(api+"/announcements/"+announcement),null).andExpect(jsonPath("$.data.title").value("A 组场地公告"));
        scoped(member,b,get(api+"/announcements"),null).andExpect(jsonPath("$.data").isEmpty());
        scoped(member,b,get(api+"/announcements/"+announcement),null).andExpect(status().isNotFound());
        scoped(other,b,put(api+"/admin/announcements/"+announcement+"/pin"),Map.of("pinned",true)).andExpect(status().isNotFound());
        var play=Map.of("title","A 组约球","content","单打训练","visibility","PUBLIC",
            "location","球馆","contact","仅参与者可见","maxParticipants",1,"eventTime",Instant.now().plusSeconds(86400).toString());
        String meetup=id(scoped(owner,a,post(api+"/play-posts"),play));
        String meetupPath=api+"/play-posts/"+meetup;
        scoped(member,a,get(meetupPath),null).andExpect(jsonPath("$.data.contact").doesNotExist());
        scoped(member,b,post(meetupPath+"/participants"),null).andExpect(status().isNotFound());
        scoped(member,a,post(meetupPath+"/participants"),null).andExpect(status().isOk());
        scoped(member,a,post(meetupPath+"/participants"),null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAY_ALREADY_JOINED"));
        scoped(owner,a,post(meetupPath+"/participants"),null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAY_POST_FULL"));
        scoped(member,a,get(meetupPath),null).andExpect(jsonPath("$.data.contact").value("仅参与者可见"));
        scoped(owner,a,put(meetupPath),play).andExpect(status().isOk());
        scoped(member,a,get(api+"/notifications"),null).andExpect(jsonPath("$.data.length()").value(1));
        scoped(member,b,get(api+"/notifications"),null).andExpect(jsonPath("$.data").isEmpty());
        scoped(member,b,get(api+"/users/me/activity/play"),null).andExpect(jsonPath("$.data.items").isEmpty());
        scoped(member,a,delete(meetupPath+"/participants/me"),null).andExpect(status().isOk());
        scoped(member,a,get(meetupPath),null).andExpect(jsonPath("$.data.participant_count").value(0));

        var png=java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/O9UAAAAASUVORK5CYII=");
        var image=new org.springframework.mock.web.MockMultipartFile("file","paddle.png","image/png",png);
        String photo=id(scoped(owner,a,multipart(api+"/files/images").file(image),null));
        var listing=Map.of("title","A 组底板","content","测试二手","price","120","contact","本组站内约定","visibility","PUBLIC","imageId",photo);
        scoped(owner,b,post(api+"/market-posts"),listing).andExpect(status().isUnprocessableEntity());
        String product=id(scoped(owner,a,post(api+"/market-posts"),listing));
        scoped(member,a,get(api+"/public/market-images/"+photo),null).andExpect(content().bytes(png));
        scoped(member,b,get(api+"/public/market-images/"+photo),null).andExpect(status().isNotFound());
        scoped(owner,b,post(api+"/market-posts/"+product+"/mark-sold"),null).andExpect(status().isNotFound());
        scoped(member,a,post(api+"/market-posts/"+product+"/mark-sold"),null).andExpect(status().isForbidden());
        scoped(owner,a,post(api+"/market-posts/"+product+"/mark-sold"),null).andExpect(status().isOk());
        scoped(member,a,get(api+"/market-posts/"+product),null).andExpect(jsonPath("$.data.status").value("SOLD"));
        scoped(owner,b,get(api+"/users/me/activity/posts"),null).andExpect(jsonPath("$.data.items").isEmpty());

        String forum=id(scoped(owner,a,post(api+"/forum/posts"),Map.of("title","A 组经验","category","GENERAL","content","发球练习")));
        String thread=api+"/forum/posts/"+forum;
        scoped(member,a,post(thread+"/comments"),Map.of("content","谢谢分享")).andExpect(status().isOk());
        scoped(member,b,get(thread+"/comments"),null).andExpect(status().isNotFound());
        String report=id(scoped(member,a,post(thread+"/reports"),Map.of("reason","测试举报")));
        scoped(member,b,get(api+"/forum/reports/"+report),null).andExpect(status().isNotFound());
        scoped(member,b,get(api+"/forum/reports/me"),null).andExpect(jsonPath("$.data.items").isEmpty());
        scoped(other,b,put(api+"/admin/forum/reports/"+report),Map.of("action","HIDE","note","不能跨组审核")).andExpect(status().isNotFound());
        scoped(owner,a,put(api+"/admin/forum/reports/"+report),Map.of("action","HIDE","note","本组处理")).andExpect(status().isOk());
        scoped(member,a,get(thread),null).andExpect(status().isNotFound());
    }

    @Test
    void memberQrIsScopedAndCannotBeReusedAfterLeavingAndRejoining() throws Exception {
        var owner=user(); var member=user(); var other=user();
        String a=create(owner,"身份 A","四川省 · 成都市"), b=create(other,"身份 B","重庆市");
        decide(owner,a,apply(member,a),true).andExpect(status().isOk());
        decide(other,b,apply(owner,b),true).andExpect(status().isOk());
        var code=data(scoped(member,a,post("/api/v1/membership/me/qr"),null));
        assertEquals(60,code.path("expiresIn").asInt());
        String check="/api/v1/public/member-verifications/"+code.path("token").asText();
        scoped(owner,a,get(check),null).andExpect(status().isOk()).andExpect(jsonPath("$.data.organizationName").value("身份 A"))
            .andExpect(jsonPath("$.data.phone").doesNotExist());
        scoped(owner,b,get(check),null).andExpect(status().isNotFound());
        request(member,delete(a+"/members/me"),null).andExpect(status().isOk());
        scoped(owner,a,get(check),null).andExpect(status().isNotFound());
        decide(owner,a,apply(member,a),true).andExpect(status().isOk());
        scoped(owner,a,get(check),null).andExpect(status().isNotFound());
    }

    @Test
    void onlyTheNominatedMemberCanAcceptPresidency() throws Exception {
        var owner=user(); var successor=user(); var other=user();
        String club=create(owner,"移交测试","四川省 · 成都市"), outside=create(other,"另一个组织","重庆市");
        decide(owner,club,apply(successor,club),true).andExpect(status().isOk());
        request(owner,delete(club+"/members/me"),null).andExpect(status().isConflict());
        request(owner,post(club+"/transfer"),Map.of("userId",other.id)).andExpect(status().isForbidden());
        request(other,post(outside+"/transfer/accept"),null).andExpect(status().isForbidden());
        request(owner,post(club+"/transfer"),Map.of("userId",successor.id)).andExpect(status().isOk());
        request(owner,post(club+"/transfer"),Map.of("userId",successor.id)).andExpect(status().isConflict());
        request(successor,get(club+"/transfer"),null).andExpect(jsonPath("$.data.to_user_id").value(successor.id.toString()));
        request(owner,post(club+"/transfer/accept"),null).andExpect(status().isForbidden());
        request(owner,delete(club+"/transfer"),null).andExpect(status().isOk());
        request(successor,post(club+"/transfer/accept"),null).andExpect(status().isForbidden());
        request(owner,post(club+"/transfer"),Map.of("userId",successor.id)).andExpect(status().isOk());
        request(successor,post(club+"/transfer/accept"),null).andExpect(status().isOk());
        request(successor,get(club),null).andExpect(jsonPath("$.data.role").value("PRESIDENT"));
        request(owner,get(club),null).andExpect(jsonPath("$.data.role").value("ADMIN"));
        assertEquals(1,jdbc.queryForObject("""
            select count(*) from org_memberships where organization_id=? and role='PRESIDENT' and left_at is null
            """,Integer.class,UUID.fromString(club.substring(ROOT.length()+1))));
        request(owner,delete(club+"/members/me"),null).andExpect(status().isOk());
        request(owner,get(club+"/members"),null).andExpect(status().isForbidden());
    }

    @Test
    void legacyDirectoryLinkDoesNotRewriteExistingRolesOrMembership() throws Exception {
        var member=user();
        jdbc.update("insert into memberships(id,user_id,member_number,status,joined_at) values(?,?,?,'ACTIVE',now())",
            UUID.randomUUID(),member.id,member.account);
        request(member,get(ROOT+"/mine"),null).andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].legacy").value(true)).andExpect(jsonPath("$.data[0].legacy_member").value(true))
            .andExpect(jsonPath("$.data[0].role").isEmpty());
        String legacy=ROOT+"/d135e4b4-0a80-46d1-84e9-3db2a2d14501";
        request(member,post(legacy+"/applications"),Map.of("realName","申请球友")).andExpect(status().isConflict());
        request(member,get(legacy+"/members"),null).andExpect(status().isForbidden());
        request(member,post(ROOT),Map.of("name"," A ","kind","SCHOOL")).andExpect(status().isBadRequest());
    }

    private void rejectsUnauthenticated(MockHttpServletRequestBuilder req) throws Exception {
        mvc.perform(req).andExpect(status().isUnauthorized());
    }
    private String create(Account user,String name,String region) throws Exception {
        return ROOT+"/"+id(request(user,post(ROOT),Map.of("name",name,"kind","CLUB","region",region)));
    }
    private String apply(Account user,String org) throws Exception {
        return id(request(user,post(org+"/applications"),Map.of("realName","申请球友","reason","喜欢乒乓球")));
    }
    private ResultActions decide(Account user,String org,String id,boolean approve) throws Exception {
        return request(user,post(org+"/applications/"+id+"/decision"),Map.of("approve",approve));
    }
    private String id(ResultActions result) throws Exception {
        return data(result).path("id").asText();
    }
    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()).path("data");
    }
    private static UUID orgId(String org) { return UUID.fromString(org.substring(ROOT.length()+1)); }
    private ResultActions scoped(Account account,String org,MockHttpServletRequestBuilder req,Object body) throws Exception {
        return request(account,req.header("X-Organization-Id",orgId(org).toString()),body);
    }
    private ResultActions request(Account user,MockHttpServletRequestBuilder req,Object body) throws Exception {
        req.header("Authorization","Bearer "+jwt.issueAccess(new AuthPrincipal(user.id,user.account)));
        if (body!=null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        return mvc.perform(req);
    }
    private Account user() {
        UUID id=UUID.randomUUID();
        String account="orgqa_"+id.toString().substring(0,8);
        jdbc.update("insert into users(id,account,password_hash,status) values(?,?,?,'NORMAL')",id,account,"unused-in-http-authorization-test");
        jdbc.update("insert into user_profiles(user_id,nickname) values(?,?)",id,account);
        return new Account(id,account);
    }
    private record Account(UUID id,String account) {}
}
