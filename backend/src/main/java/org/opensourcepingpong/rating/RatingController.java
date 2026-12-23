package org.opensourcepingpong.rating;

import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.opensourcepingpong.organization.OrganizationScope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/v1")
public class RatingController {
 private final JdbcTemplate jdbc; public RatingController(JdbcTemplate jdbc){this.jdbc=jdbc;}
 private static final String RANKING_FROM = """
     from rating_accounts r join user_profiles p on p.user_id=r.user_id
     join competition_active_members m on m.user_id=r.user_id and m.organization_id=r.organization_id
     where r.organization_id=?
     """;
 @GetMapping({"/ratings/ranking","/ratings/leaderboard"}) ApiResponse<?> ranking(){return ApiResponse.ok(jdbc.queryForList(
     "select r.user_id,r.current_rating,r.highest_rating,r.rated_matches,r.wins,r.losses,p.nickname,p.avatar_url "
     + RANKING_FROM + " order by r.current_rating desc,r.rated_matches desc,r.user_id",OrganizationScope.current().id()));}
 @GetMapping("/ratings/leaderboard/paged") ApiResponse<?> rankingPage(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="") String query) {
   int safePage=Math.max(1,page), size=20;
   String term=query.strip();
   if(term.length()>40)term=term.substring(0,40);
   var items=jdbc.queryForList("""
       with ranked as (
         select r.user_id,r.current_rating,r.highest_rating,r.rated_matches,r.wins,r.losses,p.nickname,p.avatar_url,
                row_number() over (order by r.current_rating desc,r.rated_matches desc,r.user_id) rank
         """ + RANKING_FROM + """
       )
       select * from ranked where strpos(lower(nickname),lower(?))>0 order by rank limit ? offset ?
       """,OrganizationScope.current().id(),term,size+1,(safePage-1L)*size);
   return ApiResponse.ok(java.util.Map.of("items",items.stream().limit(size).toList(),"page",safePage,"hasMore",items.size()>size));
 }
 @GetMapping("/ratings/me") ApiResponse<?> me(@AuthenticationPrincipal AuthPrincipal p){return userRating(p.userId());}
 @GetMapping("/ratings/me/history") ApiResponse<?> history(@AuthenticationPrincipal AuthPrincipal p){return ApiResponse.ok(jdbc.queryForList("""
     select l.id,l.source_type,l.competition_id,l.match_id,l.opponent_user_id,l.rating_before,l.rating_delta,l.rating_after,l.result,l.created_at,
            c.title competition_title,p.nickname opponent_name
     from rating_ledger l left join competitions c on c.id=l.competition_id and c.organization_id=l.organization_id
       left join user_profiles p on p.user_id=l.opponent_user_id
     where l.user_id=? and l.organization_id=? order by l.created_at desc,l.stage_order desc nulls last,l.round_number desc nulls last,l.match_number desc nulls last,l.id
     """,p.userId(),OrganizationScope.current().id()));}
 @GetMapping({"/ratings/{userId}/history","/ratings/users/{userId}/history"}) ApiResponse<?> publicHistory(@PathVariable UUID userId){return ApiResponse.ok(jdbc.queryForList("select source_type,competition_id,match_id,rating_before,rating_delta,rating_after,result,created_at from rating_ledger where user_id=? and organization_id=? order by created_at desc",userId,OrganizationScope.current().id()));}
 @GetMapping("/ratings/users/{userId}") ApiResponse<?> userRating(@PathVariable UUID userId){return ApiResponse.ok(jdbc.queryForList("""
     select r.user_id,r.current_rating,r.highest_rating,r.rated_matches,r.wins,r.losses,p.nickname,p.avatar_url
     from rating_accounts r join user_profiles p on p.user_id=r.user_id where r.user_id=? and r.organization_id=?
     """,userId,OrganizationScope.current().id()).stream().findFirst().orElse(null));}
}
