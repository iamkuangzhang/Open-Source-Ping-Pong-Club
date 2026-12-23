package org.opensourcepingpong.community;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import java.util.stream.StreamSupport;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@org.springframework.context.annotation.Import(org.opensourcepingpong.organization.LegacyContractTestPolicy.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CommunityActionsIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    @Test void dismissedOrHiddenReportsStayVisibleOnlyToTheReporter() throws Exception {
        var author = user(false, false);
        var reporter = user(false, false);
        var outsider = user(false, false);
        var moderator = user(true, false);
        UUID postId = create("/api/v1/forum/posts", author, Map.of("category","赛事交流","title","验收帖子","content","举报验收"));
        UUID reportId = create("/api/v1/forum/posts/"+postId+"/reports", reporter, Map.of("reason","测试处理结果"));
        String mine = "/api/v1/forum/reports/me";
        mvc.perform(get(mine)).andExpect(status().isUnauthorized());
        mvc.perform(get(mine).with(auth(outsider))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(mine).with(auth(reporter))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].status").value("PENDING"));
        mvc.perform(put("/api/v1/admin/forum/reports/{id}",reportId).with(auth(moderator))
            .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"HIDE\",\"note\":\"已处理\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/forum/posts/{id}",postId)).andExpect(status().isNotFound());
        mvc.perform(get(mine).with(auth(reporter))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].status").value("HIDDEN"))
            .andExpect(jsonPath("$.data.items[0].post_title").value("验收帖子"));
    }

    @Test void sellerCanRelistOnlyTheirOwnOffShelfListing() throws Exception {
        var seller=user(false,false);
        var outsider=user(false,false);
        UUID id=create("/api/v1/market-posts",seller,Map.of("title","待上架球拍","content","验收","price","120"));
        String detail="/api/v1/market-posts/{id}";
        mvc.perform(delete(detail,id).with(auth(seller))).andExpect(status().isOk());
        mvc.perform(get(detail,id)).andExpect(status().isNotFound());
        mvc.perform(get(detail,id).with(auth(seller))).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("OFF_SHELF"));
        mvc.perform(post(detail+"/relist",id).with(auth(outsider))).andExpect(status().isForbidden());
        mvc.perform(post(detail+"/relist",id).with(auth(seller))).andExpect(status().isOk());
        mvc.perform(get(detail,id)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ON_SALE"));
        mvc.perform(post(detail+"/mark-sold",id).with(auth(seller))).andExpect(status().isOk());
        mvc.perform(post(detail+"/relist",id).with(auth(seller))).andExpect(status().isConflict());
    }

    @Test void uploadedMarketImageIsOnlyPublishedWithAnOwnersActiveListing() throws Exception {
        var seller=user(false,false);
        var stranger=user(false,false);
        byte[] png=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a41cAAAAASUVORK5CYII=");
        var file=new org.springframework.mock.web.MockMultipartFile("file","sample.png","image/png",png);
        mvc.perform(multipart("/api/v1/files/images").file(file)).andExpect(status().isUnauthorized());
        var response=mvc.perform(multipart("/api/v1/files/images").file(file).with(auth(seller))).andExpect(status().isOk()).andReturn().getResponse();
        UUID photo=UUID.fromString(json.readTree(response.getContentAsByteArray()).path("data").path("id").asText());
        mvc.perform(get("/api/v1/public/market-images/{id}",photo)).andExpect(status().isNotFound());
        Map<String,Object> post=Map.of("title","验收器材","content","简短说明","price","300","imageId",photo);
        mvc.perform(post("/api/v1/market-posts").with(auth(stranger)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(post)))
            .andExpect(status().isUnprocessableEntity());
        UUID id=create("/api/v1/market-posts",seller,post);
        mvc.perform(get("/api/v1/public/market-images/{id}",photo)).andExpect(status().isOk()).andExpect(content().bytes(png));
        mvc.perform(delete("/api/v1/market-posts/{id}",id).with(auth(seller))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/public/market-images/{id}",photo)).andExpect(status().isNotFound());
    }

    @Test void playContactOnlyVisibleToOwnerAndCurrentParticipants() throws Exception {
        var owner = user(false, false);
        var player = user(false, false);
        var outsider = user(false, false);
        String prefix = "/api/v1/play-posts";
        UUID id = create(prefix, owner, Map.of("title", "约球联系方式验收", "content", "单打", "maxParticipants", 2,
            "eventTime", Instant.now().plusSeconds(3600).toString(), "location", "球馆", "contact", "QA-only contact"));
        mvc.perform(get(prefix)).andExpect(status().isOk()).andExpect(jsonPath("$.data[*].contact").isEmpty());
        mvc.perform(get(prefix + "/{id}", id)).andExpect(status().isOk()).andExpect(jsonPath("$.data.contact").doesNotExist());
        mvc.perform(get(prefix + "/{id}", id).with(auth(outsider))).andExpect(status().isOk()).andExpect(jsonPath("$.data.contact").doesNotExist());
        mvc.perform(get(prefix + "/{id}", id).with(auth(owner))).andExpect(status().isOk()).andExpect(jsonPath("$.data.contact").value("QA-only contact"));
        mvc.perform(post(prefix + "/{id}/participants", id).with(auth(player))).andExpect(status().isOk());
        mvc.perform(get(prefix + "/{id}", id).with(auth(player))).andExpect(status().isOk()).andExpect(jsonPath("$.data.contact").value("QA-only contact"));
        mvc.perform(delete(prefix + "/{id}/participants/me", id).with(auth(player))).andExpect(status().isOk());
        mvc.perform(get(prefix + "/{id}", id).with(auth(player))).andExpect(status().isOk()).andExpect(jsonPath("$.data.contact").doesNotExist());
    }

    @Test void pinnedMembersOnlyAnnouncementsStayPrivate() throws Exception {
        var admin=user(true,false);
        var ordinary=user(false,false);
        var member=user(false,true);
        UUID secret=create("/api/v1/admin/announcements",admin,Map.of("title","内部安排","content","仅成员","visibility","MEMBERS_ONLY"));
        UUID newer=create("/api/v1/admin/announcements",admin,Map.of("title","公开通知","content","公开","visibility","PUBLIC"));
        String pin="/api/v1/admin/announcements/{id}/pin";
        mvc.perform(put(pin,secret).with(auth(ordinary)).contentType(MediaType.APPLICATION_JSON).content("{\"pinned\":true}"))
            .andExpect(status().isForbidden());
        mvc.perform(put(pin,secret).with(auth(admin)).contentType(MediaType.APPLICATION_JSON).content("{\"pinned\":true}"))
            .andExpect(status().isOk());
        var privateList = json.readTree(mvc.perform(get("/api/v1/announcements").with(auth(member)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");
        List<String> visible = StreamSupport.stream(privateList.spliterator(),false).map(row->row.path("id").asText()).toList();
        assertTrue(visible.indexOf(secret.toString())>=0 && visible.indexOf(secret.toString())<visible.indexOf(newer.toString()));
        mvc.perform(get("/api/v1/announcements/{id}",secret)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/announcements/{id}",secret).with(auth(ordinary))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/announcements/{id}",secret).with(auth(member))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.pinned_at").isNotEmpty());
        mvc.perform(delete("/api/v1/admin/announcements/{id}",secret).with(auth(admin))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/announcements/{id}",secret).with(auth(member))).andExpect(status().isNotFound());
    }

    @Test void joinDuplicateCapacityLeaveAndCancellationAreEnforced() throws Exception {
        var owner=user(false,false);
        var a=user(false,false);
        var b=user(false,false);
        UUID post=create("/api/v1/play-posts",owner,Map.of("title","练球","content","单打","maxParticipants",1,
            "eventTime",Instant.now().plusSeconds(3600).toString(),"location","球馆"));
        String join="/api/v1/play-posts/{id}/participants", detail="/api/v1/play-posts/{id}";
        mvc.perform(post(join,post).with(auth(a))).andExpect(status().isOk());
        mvc.perform(get(detail,post).with(auth(a))).andExpect(status().isOk()).andExpect(jsonPath("$.data.joined").value(true));
        mvc.perform(post(join,post).with(auth(a))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAY_ALREADY_JOINED"));
        mvc.perform(post(join,post).with(auth(b))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAY_POST_FULL"));
        mvc.perform(delete(join+"/me",post).with(auth(a))).andExpect(status().isOk());
        mvc.perform(post(join,post).with(auth(b))).andExpect(status().isOk());
        mvc.perform(delete(detail,post).with(auth(b))).andExpect(status().isForbidden());
        mvc.perform(delete(detail,post).with(auth(owner))).andExpect(status().isOk());
        mvc.perform(get(detail,post).with(auth(b))).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELLED"));
        mvc.perform(post(join,post).with(auth(a))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLAY_POST_NOT_OPEN"));
    }

    @Test void marketOwnershipAndIdempotentNotificationReads() throws Exception {
        var seller=user(false,false);
        var ordinary=user(false,false);
        UUID post=create("/api/v1/market-posts",seller,Map.of("title","球拍","content","自用器材","price","100"));
        String detail="/api/v1/market-posts/{id}";
        mvc.perform(put(detail,post).with(auth(ordinary)).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"改\",\"content\":\"不允许\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post(detail+"/mark-sold",post).with(auth(ordinary))).andExpect(status().isForbidden());
        mvc.perform(post(detail+"/mark-sold",post).with(auth(seller))).andExpect(status().isOk());
        mvc.perform(get(detail,post)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SOLD"));
        mvc.perform(delete(detail,post).with(auth(ordinary))).andExpect(status().isForbidden());
        mvc.perform(delete(detail,post).with(auth(seller))).andExpect(status().isConflict());
        mvc.perform(get(detail,post)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SOLD"));
        mvc.perform(post(detail+"/mark-sold",post).with(auth(seller))).andExpect(status().isOk());
        assertEquals("SOLD",jdbc.queryForObject("select status from community_posts where id=?",String.class,post));

        UUID first=notification(seller), second=notification(seller), other=notification(ordinary);
        String read="/api/v1/notifications/{id}/read";
        mvc.perform(post(read,first).with(auth(ordinary))).andExpect(status().isNotFound());
        mvc.perform(post(read,first).with(auth(seller))).andExpect(status().isOk());
        mvc.perform(post(read,first).with(auth(seller))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/notifications/read-all").with(auth(seller))).andExpect(status().isOk());
        assertEquals(2,jdbc.queryForObject("select count(*) from notifications where id in (?,?) and read_at is not null",Integer.class,first,second));
        assertEquals(0,jdbc.queryForObject("select count(*) from notifications where id=? and read_at is not null",Integer.class,other));
    }

    private AuthPrincipal user(boolean admin,boolean active) {
        UUID id=UUID.randomUUID();
        String account="qa_com_"+id.toString().substring(0,8);
        jdbc.update("insert into users(id,account,password_hash,status) values (?,?,?,'NORMAL')",id,account,"unused");
        if (admin) jdbc.update("""
            insert into user_organization_roles(id,user_id,role_id,granted_by,granted_at)
            select ?,?,id,?,now() from organization_roles where code='PRESIDENT'
            """,UUID.randomUUID(),id,id);
        if (active) jdbc.update("insert into memberships(id,user_id,member_number,status,joined_at) values (?,?,?,'ACTIVE',now())",
            UUID.randomUUID(),id,"QA-"+id.toString().substring(0,12));
        return new AuthPrincipal(id,account);
    }

    private UUID notification(AuthPrincipal user) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into notifications(id,user_id,notification_type,title,content) values (?,?,'QA','测试','验证')",id,user.userId());
        return id;
    }

    private RequestPostProcessor auth(AuthPrincipal user) {
        return authentication(new UsernamePasswordAuthenticationToken(user,null,List.of()));
    }

    private UUID create(String path,AuthPrincipal user,Map<String,Object> data) throws Exception {
        var result=mvc.perform(post(path).with(auth(user)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data)))
            .andExpect(status().isOk()).andReturn().getResponse();
        return UUID.fromString(json.readTree(result.getContentAsByteArray()).path("data").path("id").asText());
    }
}
