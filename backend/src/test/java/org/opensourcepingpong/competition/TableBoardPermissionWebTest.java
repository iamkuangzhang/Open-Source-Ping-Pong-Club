package org.opensourcepingpong.competition;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.auth.JwtService;
import org.opensourcepingpong.common.security.SecurityConfiguration;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;

/** Sprint 5 · 球台看板必须后端鉴权，且拒绝时不查询业务数据。 */
@WebMvcTest(controllers = TableBoardController.class)
@Import(SecurityConfiguration.class)
class TableBoardPermissionWebTest {
  @MockBean JwtService jwtService;
  @MockBean org.opensourcepingpong.user.domain.UserRepository users;
  @MockBean TableBoardService boards;
  @MockBean AuthorizationService authorization;
  @Autowired MockMvc mvc;

  private final UUID user = UUID.randomUUID();
  private final UUID competition = UUID.randomUUID();
  private final UsernamePasswordAuthenticationToken principal = new UsernamePasswordAuthenticationToken(
      new AuthPrincipal(user, "member"), null, List.of());

  @Test
  void ordinaryUserCannotReadTableBoard() throws Exception {
    when(authorization.allows(any(), any())).thenReturn(false);

    mvc.perform(get("/api/v1/admin/competitions/{id}/table-board", competition).with(authentication(principal)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));

    verifyNoInteractions(boards);
  }

  @Test
  void scorekeeperCanReadTableBoard() throws Exception {
    when(authorization.allows(user, Permission.MATCH_SCORE_EDIT)).thenReturn(true);
    when(boards.board(competition)).thenReturn(Map.of("competition_id", competition.toString(),
        "playing_count", 1, "ready_count", 2, "tables", List.of(), "unscheduled", List.of()));

    mvc.perform(get("/api/v1/admin/competitions/{id}/table-board", competition).with(authentication(principal)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.playing_count").value(1))
        .andExpect(jsonPath("$.data.ready_count").value(2));
  }

  @Test
  void unauthenticatedReadIsRejectedWith401() throws Exception {
    mvc.perform(get("/api/v1/admin/competitions/{id}/table-board", competition))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("AUTH_TOKEN_EXPIRED"));

    verifyNoInteractions(boards);
  }
}
