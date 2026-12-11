package org.opensourcepingpong.competition;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.competition.algorithm.ScoreValidator;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class MatchController {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private final ScheduleService schedules;

    public MatchController(JdbcTemplate jdbc, AuthorizationService auth, ScheduleService schedules) {
        this.jdbc = jdbc;
        this.auth = auth;
        this.schedules = schedules;
    }

    @GetMapping("/matches/{id}")
    ApiResponse<?> get(@PathVariable UUID id) {
        var rows = jdbc.queryForList("""
            select m.*, a.nickname player_a_name, b.nickname player_b_name, c.status competition_status
            from matches m join competitions c on c.id=m.competition_id
            left join user_profiles a on a.user_id=m.player_a_user_id
            left join user_profiles b on b.user_id=m.player_b_user_id
            where m.id=? and c.status<>'DRAFT' and not c.cancelled_from_draft
            """, id);
        if (rows.isEmpty()) throw missing();
        var view = new LinkedHashMap<>(rows.getFirst());
        view.remove("result_reason");
        view.put("games", jdbc.queryForList("""
            select game_number,player_a_score,player_b_score
            from match_games where match_id=? order by game_number
            """, id));
        return ApiResponse.ok(view);
    }

    @PostMapping("/admin/matches/{id}/start")
    @Transactional
    ApiResponse<Void> start(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
        auth.require(principal.userId(), Permission.MATCH_SCORE_EDIT);
        requireRunning(id);
        int changed = jdbc.update("""
            update matches m set status='PLAYING',started_at=?,version=version+1
            where m.id=? and m.status='READY'
              and m.player_a_user_id is not null and m.player_b_user_id is not null
            """, Timestamp.from(Instant.now()), id);
        if (changed != 1) throw state();
        return ApiResponse.ok(null);
    }

    @PutMapping("/admin/matches/{id}/schedule")
    @Transactional
    ApiResponse<Void> schedule(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                               @Valid @RequestBody MatchSchedule request) {
        auth.require(principal.userId(), Permission.COMPETITION_MANAGE);
        var rows = jdbc.queryForList("""
            select c.id,c.start_time,c.status from competitions c join matches m on m.competition_id=c.id where m.id=? for update of c
            """, id);
        if (rows.isEmpty()) throw missing();
        var c = rows.getFirst();
        if (!"READY".equals(c.get("status")) && !"RUNNING".equals(c.get("status"))) throw state();
        if (c.get("start_time") instanceof Timestamp start && request.scheduledAt().isBefore(start.toInstant())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"MATCH_SCHEDULE_BEFORE_START","场次时间不能早于赛事开始时间");
        }
        // The SQL expression must stay equivalent to TableBoardService.normalize:
        // both collapse every whitespace run and lowercase, so two spellings of one
        // table cannot be booked at the same time while appearing as one on the board.
        String normalizedTable = TableBoardService.normalize(request.tableNumber());
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from matches where competition_id=? and id<>? and scheduled_at=?
              and regexp_replace(lower(table_number), '[[:space:]]+', '', 'g')=?
              and status<>'COMPLETED')
            """, Boolean.class, c.get("id"), id, Timestamp.from(request.scheduledAt()), normalizedTable))) {
            throw new BusinessException(HttpStatus.CONFLICT,"MATCH_TABLE_TAKEN","该时刻同一球台已有其他场次");
        }
        int updated = jdbc.update("""
            update matches set scheduled_at=?,table_number=?,version=version+1,updated_at=now()
            where id=? and status='READY' and version=?
            """, Timestamp.from(request.scheduledAt()), request.tableNumber().strip(), id, request.version());
        if (updated != 1) throw conflict();
        return ApiResponse.ok(null);
    }

    @Transactional
    @PutMapping("/admin/matches/{id}/score")
    ApiResponse<Void> score(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                            @Valid @RequestBody ScoreRequest request) {
        auth.require(principal.userId(), Permission.MATCH_SCORE_EDIT);
        requireRunning(id);
        var rows = jdbc.queryForList(
            "select player_a_user_id,player_b_user_id,best_of,status,version from matches where id=?", id);
        if (rows.isEmpty()) throw missing();
        var match = rows.getFirst();
        if (((Number) match.get("version")).longValue() != request.version()) throw conflict();
        if (!"PLAYING".equals(match.get("status"))
            || match.get("player_a_user_id") == null || match.get("player_b_user_id") == null) throw state();

        List<ScoreValidator.Game> games = request.games().stream()
            .map(game -> new ScoreValidator.Game(game.a(), game.b())).toList();
        int winningSlot;
        try {
            winningSlot = ScoreValidator.matchWinner(((Number) match.get("best_of")).intValue(), games);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "MATCH_INVALID_SCORE", "比分不合法");
        }
        UUID winner = (UUID) match.get(winningSlot == 0 ? "player_a_user_id" : "player_b_user_id");
        UUID loser = (UUID) match.get(winningSlot == 0 ? "player_b_user_id" : "player_a_user_id");
        int changed = jdbc.update("""
            update matches m set status='COMPLETED',result_type='NORMAL',winner_user_id=?,loser_user_id=?,
                player_a_games=?,player_b_games=?,completed_at=?,rating_eligible=true,version=version+1
            where m.id=? and m.version=? and m.status='PLAYING'
            """, winner, loser,
            (int) games.stream().filter(game -> ScoreValidator.winner(game) == 0).count(),
            (int) games.stream().filter(game -> ScoreValidator.winner(game) == 1).count(),
            Timestamp.from(Instant.now()), id, request.version());
        if (changed != 1) throw conflict();

        saveGames(id, games, (UUID) match.get("player_a_user_id"), (UUID) match.get("player_b_user_id"));
        schedules.advance(id, winner);
        return ApiResponse.ok(null);
    }

    @Transactional
    @PostMapping("/admin/matches/{id}/walkover")
    ApiResponse<Void> walkover(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                              @Valid @RequestBody SpecialResult request) {
        return special(principal.userId(), id, request, false);
    }

    /** Explicit pre-confirmation correction; completed matches are still immutable through the normal score API. */
    @PutMapping("/admin/matches/{id}/correct-score")
    @Transactional
    ApiResponse<Void> correctScore(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                                   @Valid @RequestBody CorrectionRequest request) {
        auth.require(principal.userId(), Permission.COMPETITION_FINALIZE);
        requireRunning(id);
        var rows = jdbc.queryForList("""
            select competition_id,group_id,status,result_type,best_of,version,player_a_user_id,player_b_user_id,
                   player_a_games,player_b_games,winner_user_id,next_match_id,winner_to_slot
            from matches where id=? for update
            """, id);
        if (rows.isEmpty()) throw missing();
        var match = rows.getFirst();
        if (((Number) match.get("version")).longValue() != request.version()) throw conflict();
        if (!"COMPLETED".equals(match.get("status")) || !"NORMAL".equals(match.get("result_type"))) throw state();
        var games = request.games().stream().map(g -> new ScoreValidator.Game(g.a(), g.b())).toList();
        UUID a = (UUID) match.get("player_a_user_id"), b = (UUID) match.get("player_b_user_id");
        if (a == null || b == null || match.get("winner_user_id") == null) throw state();
        if (match.get("group_id") instanceof UUID group && Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from competition_group_tie_decisions where group_id=?)", Boolean.class, group))) {
            throw new BusinessException(HttpStatus.CONFLICT,"MATCH_CORRECTION_GROUP_DECIDED","小组已完成人工裁定，不能直接变更比分");
        }
        int winningSlot;
        try { winningSlot = ScoreValidator.matchWinner(((Number) match.get("best_of")).intValue(), games); }
        catch (IllegalArgumentException ex) { throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,"MATCH_INVALID_SCORE","比分不合法"); }
        UUID before = (UUID) match.get("winner_user_id"), winner = winningSlot == 0 ? a : b, loser = winningSlot == 0 ? b : a;
        UUID next = (UUID) match.get("next_match_id");
        if (next != null && !Objects.equals(before, winner)) {
            String slot = switch (String.valueOf(match.get("winner_to_slot"))) {
                case "A" -> "player_a_user_id";
                case "B" -> "player_b_user_id";
                default -> throw state();
            };
            int changed = jdbc.update("update matches set " + slot + "=?,version=version+1 where id=? and competition_id=? and status='READY' and " + slot + "=?",
                winner, next, match.get("competition_id"), before);
            if (changed != 1) throw new BusinessException(HttpStatus.CONFLICT,"MATCH_CORRECTION_DOWNSTREAM_STARTED","晋级后的场次已开始或已锁定，不能直接更换晋级选手");
        }
        int aWins = (int) games.stream().filter(g -> ScoreValidator.winner(g) == 0).count();
        int bWins = games.size() - aWins;
        jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id,before_json,after_json,reason)
            select ?,?,'MATCH_SCORE_CORRECTED','MATCH',m.id,
              jsonb_build_object('winner',m.winner_user_id,'a',m.player_a_games,'b',m.player_b_games,'version',m.version,
                'games',(select jsonb_agg(jsonb_build_array(g.player_a_score,g.player_b_score) order by g.game_number) from match_games g where g.match_id=m.id)),
              jsonb_build_object('winner',cast(? as uuid),'a',cast(? as integer),'b',cast(? as integer)),?
            from matches m where m.id=?
            """, UUID.randomUUID(), principal.userId(), winner, aWins, bWins, request.reason().strip(), id);
        jdbc.update("""
            update matches set winner_user_id=?,loser_user_id=?,player_a_games=?,player_b_games=?,version=version+1,updated_at=now()
            where id=?
            """, winner, loser, aWins, bWins, id);
        saveGames(id, games, a, b);
        return ApiResponse.ok(null);
    }

    @Transactional
    @PostMapping("/admin/matches/{id}/retirement")
    ApiResponse<Void> retirement(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                                @Valid @RequestBody SpecialResult request) {
        return special(principal.userId(), id, request, true);
    }

    private ApiResponse<Void> special(UUID operator, UUID id, SpecialResult request, boolean retired) {
        auth.require(operator, Permission.MATCH_SCORE_EDIT);
        requireRunning(id);
        var rows = jdbc.queryForList("select player_a_user_id,player_b_user_id,best_of,status,version from matches where id=?", id);
        if (rows.isEmpty()) throw missing();
        var match = rows.getFirst();
        if (((Number) match.get("version")).longValue() != request.version()) throw conflict();
        String expected = retired ? "PLAYING" : "READY";
        UUID a = (UUID) match.get("player_a_user_id"), b = (UUID) match.get("player_b_user_id");
        if (!expected.equals(match.get("status")) || a == null || b == null) throw state();
        UUID loser = request.loserUserId();
        if (!loser.equals(a) && !loser.equals(b)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "MATCH_INVALID_PARTICIPANT", "请选择本场比赛的选手");
        }
        UUID winner = loser.equals(a) ? b : a;
        var games = request.games() == null ? List.<ScoreValidator.Game>of() : request.games().stream()
            .map(game -> new ScoreValidator.Game(game.a(), game.b())).toList();
        int[] wins = {0, 0};
        int target = ((Number) match.get("best_of")).intValue() / 2 + 1;
        try {
            if (!retired && !games.isEmpty()) throw new IllegalArgumentException();
            for (var game : games) {
                if (++wins[ScoreValidator.winner(game)] >= target) throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "MATCH_INVALID_SCORE", "仅可保留已打完且未决出胜负的局分");
        }
        String kind = retired ? "RETIREMENT" : "WALKOVER";
        boolean eligible = retired && !Boolean.FALSE.equals(request.ratingEligible());
        int changed = jdbc.update("""
            update matches set status='COMPLETED',result_type=?,winner_user_id=?,loser_user_id=?,
                player_a_games=?,player_b_games=?,completed_at=now(),rating_eligible=?,result_reason=?,
                updated_at=now(),version=version+1 where id=? and version=? and status=?
            """, kind, winner, loser, wins[0], wins[1], eligible, request.reason().strip(), id, request.version(), expected);
        if (changed != 1) throw conflict();
        saveGames(id, games, a, b);
        schedules.advance(id, winner);
        jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id,before_json,after_json,reason)
            values(?,?,'MATCH_SPECIAL_RESULT','MATCH',?,jsonb_build_object('status',cast(? as text)),
                jsonb_build_object('resultType',cast(? as text),'loserUserId',cast(? as uuid),'ratingEligible',cast(? as boolean)),?)
            """, UUID.randomUUID(), operator, id, expected, kind, loser, eligible, request.reason().strip());
        return ApiResponse.ok(null);
    }

    private void requireRunning(UUID match) {
        var competitions = jdbc.queryForList("""
            select c.status from competitions c join matches m on m.competition_id=c.id
            where m.id=? for share of c
            """, match);
        if (competitions.isEmpty()) throw missing();
        if (!"RUNNING".equals(competitions.getFirst().get("status"))) throw state();
    }

    private void saveGames(UUID id, List<ScoreValidator.Game> games, UUID a, UUID b) {
        jdbc.update("delete from match_games where match_id=?", id);
        for (int index = 0; index < games.size(); index++) {
            var game = games.get(index);
            jdbc.update("""
                insert into match_games(id,match_id,game_number,player_a_score,player_b_score,winner_user_id)
                values(?,?,?,?,?,?)
                """, UUID.randomUUID(), id, index + 1, game.a(), game.b(),
                ScoreValidator.winner(game) == 0 ? a : b);
        }
    }

    private static BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND", "场次不存在");
    }

    private static BusinessException conflict() {
        return new BusinessException(HttpStatus.CONFLICT, "MATCH_VERSION_CONFLICT", "比赛数据已被修改");
    }

    private static BusinessException state() {
        return new BusinessException(HttpStatus.CONFLICT, "MATCH_INVALID_STATE", "场次状态不允许该操作");
    }

    public record ScoreRequest(long version, @NotEmpty List<Game> games) {}
    public record MatchSchedule(@NotNull @PositiveOrZero Long version, @NotNull Instant scheduledAt, @NotBlank @Size(max=30) String tableNumber) {}
    public record CorrectionRequest(@NotNull @PositiveOrZero Long version,
        @NotEmpty @Size(max=7) List<@NotNull Game> games, @NotBlank @Size(max=500) String reason) {}
    public record SpecialResult(@NotNull @PositiveOrZero Long version, @NotNull UUID loserUserId,
        @NotBlank @Size(max=500) String reason, Boolean ratingEligible, @Size(max=7) List<@NotNull Game> games) {}
    public record Game(int a, int b) {}
}
