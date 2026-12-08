package org.opensourcepingpong.competition;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.auth.JwtService;
import org.opensourcepingpong.common.security.SecurityConfiguration;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.rating.RatingSettlementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;

/**
 * US-22：满员赛事中「我已报名」与「名额已满」必须在 HTTP 层给出可区分的反馈。
 * 这里走完整的 Spring MVC + 安全过滤链 + 统一异常处理，断言状态码与响应体，不依赖数据库。
 */
@WebMvcTest(controllers = CompetitionController.class)
@Import(SecurityConfiguration.class)
class CompetitionRegistrationFeedbackWebTest {
  @MockBean JwtService jwtService;
  @MockBean org.opensourcepingpong.user.domain.UserRepository users;
  @MockBean JdbcTemplate jdbc;
  @MockBean AuthorizationService authorization;
  @MockBean ScheduleService schedules;
  @MockBean RatingSettlementService ratings;
  @Autowired MockMvc mvc;

  private final UUID user = UUID.randomUUID();
  private final UUID competition = UUID.randomUUID();
  private final UsernamePasswordAuthenticationToken principal = new UsernamePasswordAuthenticationToken(
      new AuthPrincipal(user, "member"), null, List.of());

  @Test
  void alreadyRegisteredUserOnFullCompetitionGetsDistinctConflict() throws Exception {
    stubFullCompetition();
    when(jdbc.queryForList(startsWith("select status from competition_entries"),
        eq(String.class), eq(competition), eq(user))).thenReturn(List.of("APPROVED"));

    mvc.perform(post("/api/v1/competitions/{id}/entries", competition).with(authentication(principal)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.code").value("COMPETITION_ALREADY_REGISTERED"))
        .andExpect(jsonPath("$.message").value("你已提交报名"));

    verify(jdbc, never()).update(startsWith("insert into competition_entries"), any(PreparedStatementSetter.class));
  }

  @Test
  void newUserOnFullCompetitionIsToldTheQuotaIsGone() throws Exception {
    stubFullCompetition();
    when(jdbc.queryForList(startsWith("select status from competition_entries"),
        eq(String.class), eq(competition), eq(user))).thenReturn(List.of());
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(2);

    mvc.perform(post("/api/v1/competitions/{id}/entries", competition).with(authentication(principal)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("COMPETITION_FULL"))
        .andExpect(jsonPath("$.message").value("报名已满"));

    verify(jdbc, never()).update(startsWith("insert into competition_entries"), any(PreparedStatementSetter.class));
  }

  @Test
  void approvingBeyondQuotaKeepsFullCodeButReturnsUnprocessableEntity() throws Exception {
    UUID entryId = UUID.randomUUID();
    when(jdbc.queryForList(contains("for update of c"), eq(entryId))).thenReturn(List.of(Map.of(
        "user_id", UUID.randomUUID(), "status", "PENDING", "competition_status", "REGISTRATION",
        "competition_id", competition, "max_participants", 2)));
    when(jdbc.queryForObject(startsWith("select count(*) from competition_entries where competition_id=?"),
        eq(Integer.class), eq(competition))).thenReturn(2);

    mvc.perform(post("/api/v1/admin/competition-entries/{id}/approve", entryId)
            .with(authentication(principal)))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("COMPETITION_FULL"));
  }

  private void stubFullCompetition() {
    Map<String, Object> row = new HashMap<>();
    row.put("status", "REGISTRATION");
    row.put("max_participants", 2);
    row.put("registration_requires_review", false);
    row.put("registration_scope", "PUBLIC");
    row.put("competition_type", "DAILY");
    row.put("registration_start", Timestamp.from(Instant.now().minusSeconds(3600)));
    row.put("registration_end", Timestamp.from(Instant.now().plusSeconds(3600)));
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
  }
}
