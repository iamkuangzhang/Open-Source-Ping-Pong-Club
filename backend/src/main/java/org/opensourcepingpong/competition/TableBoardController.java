package org.opensourcepingpong.competition;

import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 裁判球台看板。只读接口：裁判与赛事管理员都可以按球台查看待打、进行中的场次，
 * 开赛、录分和改期仍然走 {@link MatchController} 里已有的写接口。
 */
@RestController
@RequestMapping("/api/v1")
public class TableBoardController {
  private final TableBoardService boards;
  private final AuthorizationService auth;

  public TableBoardController(TableBoardService boards, AuthorizationService auth) {
    this.boards = boards;
    this.auth = auth;
  }

  @GetMapping("/admin/competitions/{id}/table-board")
  ApiResponse<?> board(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
    if (!auth.allows(principal.userId(), Permission.MATCH_SCORE_EDIT)
        && !auth.allows(principal.userId(), Permission.COMPETITION_MANAGE)) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "无权查看球台看板");
    }
    return ApiResponse.ok(boards.board(id));
  }
}
