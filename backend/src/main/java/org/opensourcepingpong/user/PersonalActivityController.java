package org.opensourcepingpong.user;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.OrganizationScope;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users/me/activity")
class PersonalActivityController {
    private final JdbcTemplate jdbc;
    private static final int SIZE = 20;

    PersonalActivityController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/upcoming-matches")
    ApiResponse<UpcomingMatchPage> upcomingMatches(@AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "1") int page) {
        if (page < 1) throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", "页码无效");
        var rows = jdbc.query("""
            select m.id, c.id competition_id, c.title competition_title, m.round_number, m.match_number,
                   opponent.nickname opponent_name,
                   case when m.player_a_user_id is null or m.player_b_user_id is null then 'WAITING_OPPONENT'
                        when c.status='RUNNING' then 'CAN_REPORT' else 'WAITING_EVENT' end availability
            from matches m
            join competitions c on c.id=m.competition_id
            cross join (select cast(? as uuid) user_id) viewer
            left join user_profiles opponent on opponent.user_id =
                case when m.player_a_user_id=viewer.user_id then m.player_b_user_id else m.player_a_user_id end
            where (m.player_a_user_id=viewer.user_id or m.player_b_user_id=viewer.user_id)
              and c.organization_id=?
              and c.status in ('READY','RUNNING') and m.status in ('READY','PLAYING') and m.result_type is null
            order by case when m.player_a_user_id is null or m.player_b_user_id is null then 2
                          when c.status='RUNNING' then 0 else 1 end, c.start_time asc nulls last,
                     m.round_number, m.match_number, m.id
            limit ? offset ?
            """, (rs, i) -> new UpcomingMatch(rs.getObject("id", UUID.class), rs.getObject("competition_id", UUID.class),
                    rs.getString("competition_title"), rs.getInt("round_number"), rs.getInt("match_number"),
                    rs.getString("opponent_name"), rs.getString("availability")), principal.userId(),
                    OrganizationScope.current().id(), SIZE + 1, (page - 1L) * SIZE);
        return ApiResponse.ok(new UpcomingMatchPage(rows.stream().limit(SIZE).toList(), page, rows.size() > SIZE));
    }

    @GetMapping("/competitions")
    ApiResponse<ActivityPage> competitions(@AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue="1") int page) {
        return list(principal,"competitions",page);
    }

    @GetMapping("/{section}")
    ApiResponse<ActivityPage> list(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable String section,
            @RequestParam(defaultValue="1") int page) {
        if (page < 1) throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PARAMETER","页码无效");
        String sql = switch (section) {
            case "competitions" -> """
                select c.id,'COMPETITION' kind,c.title,c.status,e.status relation,c.start_time event_at,e.registered_at sort_at
                from competition_entries e join competitions c on c.id=e.competition_id
                where e.user_id=? and c.organization_id=? and c.status<>'DRAFT' and not c.cancelled_from_draft
                """;
            case "play" -> """
                select p.id,'MEETUP' kind,p.title,
                    case when p.status='PUBLISHED' and p.event_time<=now() then 'ENDED' else p.status end status,
                    case when p.author_user_id=x.uid then 'OWNER' else 'JOINED' end relation,
                    p.event_time event_at,coalesce(j.joined_at,p.created_at) sort_at
                from (select cast(? as uuid) uid) x cross join community_posts p
                left join meetup_participants j on j.post_id=p.id and j.user_id=x.uid
                where p.post_type='MEETUP' and p.status<>'DELETED' and (p.expires_at is null or p.expires_at>now())
                    and p.organization_id=?
                    and (p.author_user_id=x.uid or (j.id is not null and (p.visibility='PUBLIC' or exists
                        (select 1 from competition_active_members m where m.user_id=x.uid and m.organization_id=p.organization_id))))
                """;
            case "posts" -> """
                select p.id,p.post_type kind,p.title,
                    case when p.post_type='MEETUP' and p.status='PUBLISHED' and p.event_time<=now() then 'ENDED' else p.status end status,
                    'OWNER' relation,p.event_time event_at,p.created_at sort_at
                from community_posts p where p.author_user_id=? and p.post_type in ('MARKETPLACE','MEETUP')
                    and p.organization_id=? and p.status<>'DELETED' and (p.expires_at is null or p.expires_at>now())
                union all
                select p.id,'FORUM' kind,p.title,p.status,'OWNER' relation,null event_at,p.created_at sort_at
                from forum_posts p where p.author_user_id=? and p.organization_id=? and p.status<>'DELETED'
                """;
            default -> throw new BusinessException(HttpStatus.BAD_REQUEST,"INVALID_PARAMETER","未知的个人记录类型");
        };
        UUID user = principal.userId();
        long offset = (page-1L)*SIZE;
        var rows = jdbc.query("select * from (" + sql + ") rows order by sort_at desc,id limit ? offset ?", (rs,i) -> {
            var event=rs.getTimestamp("event_at");
            return new Activity(rs.getObject("id",UUID.class),rs.getString("kind"),rs.getString("title"),
                rs.getString("status"),rs.getString("relation"),event == null ? null : event.toInstant(),
                rs.getTimestamp("sort_at").toInstant());
        }, switch(section) {
            case "posts" -> new Object[]{user,OrganizationScope.current().id(),user,OrganizationScope.current().id(),SIZE+1,offset};
            default -> new Object[]{user,OrganizationScope.current().id(),SIZE+1,offset};
        });
        return ApiResponse.ok(new ActivityPage(rows.stream().limit(SIZE).toList(),page,rows.size()>SIZE));
    }

    public record Activity(UUID id,String kind,String title,String status,String relation,Instant eventAt,Instant recordedAt) {}
    public record ActivityPage(List<Activity> items,int page,boolean hasMore) {}
    public record UpcomingMatch(UUID id, UUID competitionId, String competitionTitle, int roundNumber, int matchNumber,
                                String opponentName, String availability) {}
    public record UpcomingMatchPage(List<UpcomingMatch> items, int page, boolean hasMore) {}
}
