package org.opensourcepingpong.user;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
class UpcomingMatchesIntegrationTest {
    private static final String PATH = "/api/v1/users/me/activity/upcoming-matches";
    private static final Instant START = Instant.parse("2030-01-10T09:00:00Z");
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test void requiresAuthenticationAndValidPage() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).with(as(player("本人"))).param("page", "0"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test void selectsOnlyMyOpenMatchesAndPutsReportableMatchesFirstWithoutSchedulingDetails() throws Exception {
        UUID me = player("本人"), opponent = player("对手公开昵称"), other = player("其他选手"), spectator = player("旁观者");
        Event ready = event(me, "READY");
        Event running = event(me, "RUNNING");
        UUID unscheduled = match(ready, me, null, 1, "READY", null, null, null);
        UUID later = match(ready, me, opponent, 2, "READY", null, START.plusSeconds(3600), "3 号台");
        UUID earlier = match(running, opponent, me, 1, "READY", null, START, "2 号台");
        match(ready, opponent, other, 3, "READY", null, START, "4 号台");
        match(running, me, null, 2, "COMPLETED", "BYE", null, null);
        match(running, me, opponent, 3, "COMPLETED", "NORMAL", null, null);
        UUID playing = match(running, opponent, me, 4, "PLAYING", null, START, "1 号台");
        for (String excluded : List.of("DRAFT", "ARRANGING", "CANCELLED", "RESULT_CONFIRMING", "FINISHED")) {
            match(event(me, excluded), me, opponent, 1, "READY", null, START, "5 号台");
        }

        mvc.perform(get(PATH).with(as(me)).param("userId", other.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(4))
            .andExpect(jsonPath("$.data.items[0].id").value(earlier.toString()))
            .andExpect(jsonPath("$.data.items[0].competitionId").value(running.id().toString()))
            .andExpect(jsonPath("$.data.items[0].opponentName").value("对手公开昵称"))
            .andExpect(jsonPath("$.data.items[0].availability").value("CAN_REPORT"))
            .andExpect(jsonPath("$.data.items[0].scheduledAt").doesNotExist())
            .andExpect(jsonPath("$.data.items[0].tableNumber").doesNotExist())
            .andExpect(jsonPath("$.data.items[0].realName").doesNotExist())
            .andExpect(jsonPath("$.data.items[1].id").value(playing.toString()))
            .andExpect(jsonPath("$.data.items[2].id").value(later.toString()))
            .andExpect(jsonPath("$.data.items[2].availability").value("WAITING_EVENT"))
            .andExpect(jsonPath("$.data.items[3].id").value(unscheduled.toString()))
            .andExpect(jsonPath("$.data.items[3].opponentName").doesNotExist())
            .andExpect(jsonPath("$.data.items[3].availability").value("WAITING_OPPONENT"));
        mvc.perform(get(PATH).with(as(spectator))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items").isEmpty());
    }

    @Test void paginatesAfterSorting() throws Exception {
        UUID me = player("本人"), opponent = player("对手");
        Event event = event(me, "READY");
        UUID last = null;
        for (int i = 1; i <= 21; i++) last = match(event, me, opponent, i, "READY", null, START, null);
        mvc.perform(get(PATH).with(as(me))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(20)).andExpect(jsonPath("$.data.hasMore").value(true));
        mvc.perform(get(PATH).with(as(me)).param("page", "2")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.page").value(2)).andExpect(jsonPath("$.data.hasMore").value(false))
            .andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.items[0].id").value(last.toString()));
    }

    private RequestPostProcessor as(UUID id) {
        return authentication(new UsernamePasswordAuthenticationToken(new AuthPrincipal(id, "qa"), null, List.of()));
    }

    private UUID player(String nickname) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into users(id,account,password_hash,status) values(?,?,?,'NORMAL')",
            id, "s5_" + id.toString().substring(0, 20), "unused-by-test");
        jdbc.update("insert into user_profiles(user_id,nickname,real_name) values(?,?,?)", id, nickname, "不应返回实名");
        return id;
    }

    private Event event(UUID owner, String state) {
        UUID id = UUID.randomUUID(), stage = UUID.randomUUID();
        jdbc.update("""
            insert into competitions(id,title,competition_type,event_type,format,status,registration_scope,
                registration_requires_review,max_participants,best_of,location,start_time,creator_user_id)
            values (?,'测试赛','DAILY','SINGLES','ROUND_ROBIN',?,'PUBLIC',false,32,3,'测试馆',?,?)
            """, id, state, Timestamp.from(START), owner);
        jdbc.update("insert into competition_stages(id,competition_id,name,stage_type,stage_order) values(?,?,'测试阶段','ROUND_ROBIN',1)",
            stage, id);
        return new Event(id, stage);
    }

    private UUID match(Event event, UUID a, UUID b, int number, String status, String result,
                       Instant at, String table) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
            insert into matches(id,competition_id,stage_id,round_number,match_number,status,best_of,
                player_a_user_id,player_b_user_id,result_type,scheduled_at,table_number)
            values (?,?,?,1,?,?,3,?,?,?,?,?)
            """, id, event.id(), event.stage(), number, status, a, b, result, at == null ? null : Timestamp.from(at), table);
        return id;
    }

    private record Event(UUID id, UUID stage) {}
}
