package org.opensourcepingpong.competition;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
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
            select m.*, a.nickname player_a_name, b.nickname player_b_name, c.status competition_status,
                   c.start_time competition_start_time
            from matches m join competitions c on c.id=m.competition_id
            left join user_profiles a on a.user_id=m.player_a_user_id
            left join user_profiles b on b.user_id=m.player_b_user_id
            where m.id=? and c.status<>'DRAFT' and not c.cancelled_from_draft
            """, id);
        if (rows.isEmpty()) throw missing();
        var view = new LinkedHashMap<>(rows.getFirst());
        view.remove("result_reason");
        view.remove("scheduled_at");
        view.remove("table_number");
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

    @Transactional
    @PutMapping("/admin/matches/{id}/score")
    ApiResponse<Void> score(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                            @Valid @RequestBody ScoreRequest request) {
        auth.require(principal.userId(), Permission.MATCH_SCORE_EDIT);
        return recordScore(principal.userId(), id, request, false);
    }

    @Transactional
    @PutMapping("/matches/{id}/score")
    ApiResponse<Void> reportScore(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id,
                                  @Valid @RequestBody ReportRequest request) {
        return recordScore(principal.userId(), id,
            new ScoreRequest(request.version(), request.games(), request.aGames(), request.bGames()), true);
    }

    private ApiResponse<Void> recordScore(UUID operator, UUID id, ScoreRequest request, boolean participantOnly) {
        String competitionStatus = lockCompetitionStatus(id);
        var rows = jdbc.queryForList(
            "select player_a_user_id,player_b_user_id,best_of,status,version from matches where id=?", id);
        if (rows.isEmpty()) throw missing();
        var match = rows.getFirst();
        UUID a = (UUID) match.get("player_a_user_id"), b = (UUID) match.get("player_b_user_id");
        if (participantOnly && !operator.equals(a) && !operator.equals(b)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "MATCH_NOT_PARTICIPANT", "只有本场参赛者可以提交比分");
        }
        if (((Number) match.get("version")).longValue() != request.version()) throw conflict();
        if (!"RUNNING".equals(competitionStatus) || a == null || b == null || !List.of("READY", "PLAYING").contains(match.get("status"))) throw state();

        var games = gameScores(request.games());
        var result = validateResult(((Number) match.get("best_of")).intValue(), request.aGames(), request.bGames(), games);
        UUID winner = result.winningSlot() == 0 ? a : b;
        UUID loser = winner.equals(a) ? b : a;
        int changed = jdbc.update("""
            update matches m set status='COMPLETED',result_type='NORMAL',winner_user_id=?,loser_user_id=?,
                player_a_games=?,player_b_games=?,completed_at=now(),rating_eligible=true,version=version+1,updated_at=now()
            where m.id=? and m.version=? and m.status in ('READY','PLAYING')
            """, winner, loser, result.a(), result.b(), id, request.version());
        if (changed != 1) throw conflict();

        saveGames(id, games, a, b);
        schedules.advance(id, winner);
        if (participantOnly) jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id,after_json)
            values(?,?,'MATCH_SCORE_REPORTED','MATCH',?,jsonb_build_object('a',cast(? as int),'b',cast(? as int),'hasGameScores',cast(? as boolean)))
            """, UUID.randomUUID(), operator, id, result.a(), result.b(), !games.isEmpty());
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
        if (!List.of("RUNNING", "RESULT_CONFIRMING").contains(lockCompetitionStatus(id))) throw state();
        var rows = jdbc.queryForList("""
            select competition_id,group_id,status,result_type,best_of,version,player_a_user_id,player_b_user_id,
                   player_a_games,player_b_games,winner_user_id,next_match_id,winner_to_slot
            from matches where id=? for update
            """, id);
        if (rows.isEmpty()) throw missing();
        var match = rows.getFirst();
        if (((Number) match.get("version")).longValue() != request.version()) throw conflict();
        if (!"COMPLETED".equals(match.get("status")) || !"NORMAL".equals(match.get("result_type"))) throw state();
        var games = gameScores(request.games());
        UUID a = (UUID) match.get("player_a_user_id"), b = (UUID) match.get("player_b_user_id");
        if (a == null || b == null || match.get("winner_user_id") == null) throw state();
        if (match.get("group_id") instanceof UUID group && Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from competition_group_tie_decisions where group_id=?)", Boolean.class, group))) {
            throw new BusinessException(HttpStatus.CONFLICT,"MATCH_CORRECTION_GROUP_DECIDED","小组已完成人工裁定，不能直接变更比分");
        }
        var result = validateResult(((Number) match.get("best_of")).intValue(), request.aGames(), request.bGames(), games);
        UUID before = (UUID) match.get("winner_user_id"), winner = result.winningSlot() == 0 ? a : b, loser = winner.equals(a) ? b : a;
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
        int aWins = result.a(), bWins = result.b();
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
        String expected = (String) match.get("status");
        UUID a = (UUID) match.get("player_a_user_id"), b = (UUID) match.get("player_b_user_id");
        boolean validState = retired ? "PLAYING".equals(expected) || "READY".equals(expected) && Boolean.TRUE.equals(request.startedOnCourt())
            : "READY".equals(expected);
        if (!validState || a == null || b == null) throw state();
        UUID loser = request.loserUserId();
        if (!loser.equals(a) && !loser.equals(b)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "MATCH_INVALID_PARTICIPANT", "请选择本场比赛的选手");
        }
        UUID winner = loser.equals(a) ? b : a;
        var games = gameScores(request.games());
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
        if (!"RUNNING".equals(lockCompetitionStatus(match))) throw state();
    }

    private String lockCompetitionStatus(UUID match) {
        // Match updates, automatic state transition and final settlement use the same lock order.
        var competitions = jdbc.queryForList("""
            select c.status from competitions c join matches m on m.competition_id=c.id
            where m.id=? for update of c
            """, match);
        if (competitions.isEmpty()) throw missing();
        return (String) competitions.getFirst().get("status");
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

    private static List<ScoreValidator.Game> gameScores(List<Game> games) {
        return games == null ? List.of() : games.stream().map(g -> new ScoreValidator.Game(g.a(), g.b())).toList();
    }

    private static ScoreValidator.Result validateResult(int bestOf, Integer a, Integer b, List<ScoreValidator.Game> games) {
        try { return ScoreValidator.result(bestOf, a, b, games); }
        catch (IllegalArgumentException ex) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "MATCH_INVALID_SCORE", "比分不合法：请核对逐局比分是否为终局比分，以及是否与大比分一致");
        }
    }

    public record ScoreRequest(@NotNull @PositiveOrZero Long version, @Valid @Size(max=7) List<@NotNull Game> games,
        @PositiveOrZero Integer aGames, @PositiveOrZero Integer bGames) {
        public ScoreRequest(long version, List<Game> games) { this(version, games, null, null); }
    }
    public record ReportRequest(@NotNull @PositiveOrZero Long version, @NotNull @PositiveOrZero Integer aGames,
        @NotNull @PositiveOrZero Integer bGames, @Valid @Size(max=7) List<@NotNull Game> games) {}
    public record CorrectionRequest(@NotNull @PositiveOrZero Long version,
        @Valid @Size(max=7) List<@NotNull Game> games, @NotBlank @Size(max=500) String reason,
        @PositiveOrZero Integer aGames, @PositiveOrZero Integer bGames) {}
    public record SpecialResult(@NotNull @PositiveOrZero Long version, @NotNull UUID loserUserId,
        @NotBlank @Size(max=500) String reason, Boolean ratingEligible, @Valid @Size(max=7) List<@NotNull Game> games,
        Boolean startedOnCourt) {}
    public record Game(@NotNull @PositiveOrZero @JsonDeserialize(using = GamePointDeserializer.class) Integer a,
                       @NotNull @PositiveOrZero @JsonDeserialize(using = GamePointDeserializer.class) Integer b) {}

    public static final class GamePointDeserializer extends JsonDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return context.reportInputMismatch(Integer.class, "Game points must be integers");
            }
            return parser.getIntValue();
        }
    }
}
