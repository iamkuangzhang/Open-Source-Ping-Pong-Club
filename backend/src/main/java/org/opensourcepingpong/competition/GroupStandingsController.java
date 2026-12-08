package org.opensourcepingpong.competition;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class GroupStandingsController {
    private final GroupStandingsService standings;
    public GroupStandingsController(GroupStandingsService standings) { this.standings = standings; }

    @GetMapping("/competitions/{id}/group-standings")
    ApiResponse<List<GroupStandingsService.GroupView>> get(@PathVariable UUID id) {
        return ApiResponse.ok(standings.list(id));
    }

    @PutMapping("/admin/competitions/{id}/groups/{groupId}/tie-break")
    ApiResponse<Void> decide(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID id, @PathVariable UUID groupId,
            @Valid @RequestBody GroupStandingsService.Decision decision) {
        standings.decide(operator.userId(), id, groupId, decision);
        return ApiResponse.ok(null);
    }
}
