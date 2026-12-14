package org.opensourcepingpong.competition;

import jakarta.validation.constraints.*;
import java.util.*;
import java.util.stream.Collectors;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.competition.algorithm.GroupRanking;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupStandingsService {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;

    public GroupStandingsService(JdbcTemplate jdbc, AuthorizationService auth) {
        this.jdbc = jdbc;
        this.auth = auth;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<GroupView> list(UUID competitionId) {
        return jdbc.query("""
            select g.id,g.name from competition_groups g join competition_stages s on s.id=g.stage_id
            join competitions c on c.id=s.competition_id
            where c.id=? and c.status<>'DRAFT' and not c.cancelled_from_draft order by g.group_order,g.id
            """, (rs, i) -> new Group(rs.getObject("id", UUID.class), rs.getString("name")), competitionId)
            .stream().map(group -> standings(group, true)).toList();
    }

    @Transactional
    public void decide(UUID operator, UUID competitionId, UUID groupId, Decision request) {
        auth.require(operator, Permission.COMPETITION_MANAGE);
        var groups = jdbc.query("""
            select g.id,g.name from competition_groups g join competition_stages s on s.id=g.stage_id
            join competitions c on c.id=s.competition_id
            where c.id=? and g.id=? and c.status in ('RUNNING','RESULT_CONFIRMING') for update of c
            """, (rs, i) -> new Group(rs.getObject("id", UUID.class), rs.getString("name")), competitionId, groupId);
        if (groups.isEmpty()) throw conflict("该小组当前不能裁定");
        var view = standings(groups.getFirst(), true);
        if (!view.completed()) throw conflict("小组未全部完赛");
        var selected = new HashSet<>(request.orderedUserIds());
        var cohort = view.rows().stream().filter(r -> selected.contains(r.userId())).toList();
        if (cohort.isEmpty()) throw conflict("当前没有对应的并列选手");
        int start = cohort.getFirst().rank();
        var tied = view.rows().stream().filter(r -> r.rank() == start && "TIE_UNRESOLVED".equals(r.tieStatus()))
            .map(Standing::userId).collect(Collectors.toSet());
        if (tied.size() < 2 || !tied.equals(selected) || selected.size() != request.orderedUserIds().size()) {
            throw conflict("请选择同一名次下的全部并列选手");
        }
        for (int i = 0; i < request.orderedUserIds().size(); i++) {
            jdbc.update("insert into competition_group_tie_decisions(group_id,user_id,final_rank) values(?,?,?)",
                groupId, request.orderedUserIds().get(i), start+i);
        }
        jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id,after_json,reason)
            values (?,?,'GROUP_TIE_DECIDED','COMPETITION_GROUP',?,jsonb_build_object('order',cast(? as text[])),?)
            """, UUID.randomUUID(), operator, groupId,
            "{" + request.orderedUserIds().stream().map(UUID::toString).collect(Collectors.joining(",")) + "}",
            request.reason().strip());
    }

    public void requireResolved(UUID competitionId) {
        if (list(competitionId).stream().anyMatch(g -> !g.completed() || g.rows().stream().anyMatch(r -> "TIE_UNRESOLVED".equals(r.tieStatus())))) {
            throw new BusinessException(HttpStatus.CONFLICT, "GROUP_RESULTS_INCOMPLETE", "请先完成小组比赛及并列名次裁定");
        }
    }

    private GroupView standings(Group group, boolean decisions) {
        var players = jdbc.query("""
            select gm.user_id,coalesce(p.nickname,'选手') nickname
            from competition_group_members gm left join user_profiles p on p.user_id=gm.user_id
            where gm.group_id=?
            """, (rs, i) -> new Player(rs.getObject("user_id", UUID.class), rs.getString("nickname")), group.id());
        var matches = jdbc.query("""
            select m.player_a_user_id,m.player_b_user_id,m.winner_user_id,m.player_a_games,m.player_b_games,
                coalesce(sum(g.player_a_score),0) points_a,coalesce(sum(g.player_b_score),0) points_b,
                m.result_type<>'NORMAL' or count(g.id)=m.player_a_games+m.player_b_games points_known
            from matches m left join match_games g on g.match_id=m.id where m.group_id=? and m.status='COMPLETED'
                and m.result_type in ('NORMAL','WALKOVER','RETIREMENT') and m.player_a_user_id is not null
                and m.player_b_user_id is not null and m.winner_user_id in (m.player_a_user_id,m.player_b_user_id)
            group by m.id
            """, (rs, i) -> new GroupRanking.Match(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getObject(3, UUID.class), rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7), rs.getBoolean(8)), group.id());
        Map<UUID,Integer> ranks = new HashMap<>();
        if (decisions) jdbc.query("select user_id,final_rank from competition_group_tie_decisions where group_id=?",
            (org.springframework.jdbc.core.RowCallbackHandler) rs -> { ranks.put(rs.getObject(1, UUID.class), rs.getInt(2)); }, group.id());
        Map<UUID,String> names = players.stream().collect(Collectors.toMap(Player::id, Player::nickname));
        boolean completed = players.size() >= 2 && matches.size() == (long) players.size() * (players.size()-1) / 2;
        var computed = GroupRanking.rank(names.keySet(), matches, ranks).stream().map(r ->
            new Standing(r.userId(), names.get(r.userId()), r.rank(), r.wins(), r.losses(),
                !completed && "TIE_UNRESOLVED".equals(r.tieStatus()) ? "PROVISIONAL_TIE" : r.tieStatus())).toList();
        return new GroupView(group.id(), group.name(), completed, computed);
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT, "GROUP_TIE_CONFLICT", message);
    }

    private record Group(UUID id, String name) {}
    private record Player(UUID id, String nickname) {}
    public record Standing(UUID userId, String nickname, int rank, int wins, int losses, String tieStatus) {}
    public record GroupView(UUID id, String name, boolean completed, List<Standing> rows) {}
    public record Decision(@NotNull @Size(min=2) List<@NotNull UUID> orderedUserIds, @NotBlank @Size(max=500) String reason) {}
}
