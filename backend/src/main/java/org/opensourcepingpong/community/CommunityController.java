package org.opensourcepingpong.community;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.ApiResponse;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.OrganizationScope;
import org.opensourcepingpong.organization.Permission;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CommunityController {
  private final JdbcTemplate jdbc;
  private final AuthorizationService auth;

  public CommunityController(JdbcTemplate jdbc, AuthorizationService auth) {
    this.jdbc = jdbc;
    this.auth = auth;
  }

  @GetMapping("/announcements")
  ApiResponse<?> announcements(@AuthenticationPrincipal AuthPrincipal principal) {
    return posts("ANNOUNCEMENT", principal, false);
  }

  @GetMapping("/admin/announcements")
  ApiResponse<?> managedAnnouncements(@AuthenticationPrincipal AuthPrincipal p) {
    auth.require(p.userId(), Permission.ANNOUNCEMENT_MANAGE);
    return ApiResponse.ok(jdbc.queryForList("""
        select id,title,content,visibility,pinned_at,expires_at,created_at from community_posts
        where post_type='ANNOUNCEMENT' and status='PUBLISHED' and organization_id=?
        order by pinned_at desc nulls last,created_at desc,id
        """,org()));
  }

  @GetMapping({"/play-posts", "/meetups"})
  ApiResponse<?> playPosts(@AuthenticationPrincipal AuthPrincipal principal) {
    return posts("MEETUP", principal, false);
  }

  @GetMapping({"/market-posts", "/marketplace"})
  ApiResponse<?> marketPosts(@AuthenticationPrincipal AuthPrincipal principal) {
    return posts("MARKETPLACE", principal, true);
  }

  @GetMapping("/announcements/{id}")
  ApiResponse<?> announcementDetail(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
    return detail(principal, id, "ANNOUNCEMENT");
  }

  @GetMapping({"/play-posts/{id}", "/meetups/{id}"})
  ApiResponse<?> playDetail(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
    return detail(principal, id, "MEETUP");
  }

  @GetMapping({"/market-posts/{id}", "/marketplace/{id}"})
  ApiResponse<?> marketDetail(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable UUID id) {
    return detail(principal, id, "MARKETPLACE");
  }

  private ApiResponse<?> detail(AuthPrincipal principal, UUID id, String kind) {
    var rows = jdbc.queryForList("""
        select p.*,
          (select count(*) from meetup_participants mp where mp.post_id=p.id) as participant_count
        from community_posts p
        where p.id=? and p.post_type=? and p.status<>'DELETED'
          and (p.expires_at is null or p.expires_at>current_timestamp) and p.organization_id=?
        """, id, kind, org());
    if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "COMMUNITY_POST_NOT_FOUND", "post not found");
    var post = rows.getFirst();
    if ("OFF_SHELF".equals(post.get("status")) && (principal == null || !principal.userId().equals(post.get("author_user_id")))) {
      throw postMissing();
    }
    if (!visible(post, principal) && (principal == null || !principal.userId().equals(post.get("author_user_id"))
        || "ANNOUNCEMENT".equals(post.get("post_type")))) {
      throw new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "post is members only");
    }
    var view = new LinkedHashMap<>(post);
    if ("MEETUP".equals(post.get("post_type"))) {
      boolean hasJoined = principal != null && joined(id, principal.userId());
      boolean owner = principal != null && principal.userId().equals(post.get("author_user_id"));
      view.put("status", playStatus(post));
      view.put("joined", hasJoined);
      if (!owner && !hasJoined) view.remove("contact");
    } else if (principal == null || "ANNOUNCEMENT".equals(kind)) {
      view.remove("contact");
    }
    if (view.get("market_image_id") instanceof UUID photo && "PUBLIC".equals(view.get("visibility"))) {
      view.put("image_url", "/public/market-images/" + photo);
    }
    return ApiResponse.ok(view);
  }

  @PostMapping({"/admin/announcements", "/announcements"})
  ApiResponse<Map<String, UUID>> announcement(@AuthenticationPrincipal AuthPrincipal p, @Valid @RequestBody Create r) {
    auth.require(p.userId(), Permission.ANNOUNCEMENT_MANAGE);
    return create(p.userId(), "ANNOUNCEMENT", "PUBLISHED", r);
  }

  @PutMapping("/admin/announcements/{id}")
  ApiResponse<Void> updateAnnouncement(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id, @Valid @RequestBody Create r) {
    auth.require(p.userId(), Permission.ANNOUNCEMENT_MANAGE);
    int changed = jdbc.update("""
        update community_posts
        set title=?,content=?,visibility=?,expires_at=?,updated_at=current_timestamp
        where id=? and post_type='ANNOUNCEMENT' and status='PUBLISHED' and organization_id=?
        """, r.title(), r.content(), visibility(r.visibility()), sqlTimestamp(r.expiresAt()), id, org());
    if (changed != 1) throw new BusinessException(HttpStatus.NOT_FOUND, "COMMUNITY_POST_NOT_FOUND", "announcement not found");
    return ApiResponse.ok(null);
  }

  @DeleteMapping("/admin/announcements/{id}")
  ApiResponse<Void> deleteAnnouncement(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    auth.require(p.userId(), Permission.ANNOUNCEMENT_MANAGE);
    int changed = jdbc.update("update community_posts set status='DELETED',pinned_at=null,updated_at=current_timestamp where id=? and post_type='ANNOUNCEMENT' and status='PUBLISHED' and organization_id=?", id, org());
    if (changed != 1) throw new BusinessException(HttpStatus.NOT_FOUND, "COMMUNITY_POST_NOT_FOUND", "announcement not found");
    return ApiResponse.ok(null);
  }

  @PutMapping("/admin/announcements/{id}/pin")
  ApiResponse<Void> pin(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id, @Valid @RequestBody Pin r) {
    auth.require(p.userId(), Permission.ANNOUNCEMENT_MANAGE);
    if (jdbc.update("""
        update community_posts set pinned_at=case when ? then coalesce(pinned_at,now()) else null end,updated_at=now()
        where id=? and post_type='ANNOUNCEMENT' and status='PUBLISHED' and organization_id=?
        """, r.pinned(), id, org()) != 1) throw postMissing();
    return ApiResponse.ok(null);
  }
  public record Pin(@jakarta.validation.constraints.NotNull Boolean pinned) {}

  @PostMapping({"/play-posts", "/meetups"})
  ApiResponse<Map<String, UUID>> playPost(@AuthenticationPrincipal AuthPrincipal p, @Valid @RequestBody Create r) {
    validatePlay(r);
    return create(p.userId(), "MEETUP", "PUBLISHED", r);
  }

  @PutMapping({"/play-posts/{id}", "/meetups/{id}"})
  @Transactional
  ApiResponse<Void> updatePlayPost(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id, @Valid @RequestBody Create r) {
    validatePlay(r);
    requireOwner(id, p.userId(), "MEETUP", "PLAY_POST_NOT_FOUND", "PLAY_POST_NOT_OWNER");
    Integer joined = jdbc.queryForObject("select count(*) from meetup_participants where post_id=?", Integer.class, id);
    if (joined != null && r.maxParticipants() < joined) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PLAY_POST_CAPACITY_BELOW_PARTICIPANTS", "max participants cannot be lower than joined participants");
    }
    int changed = jdbc.update("""
        update community_posts
        set title=?,content=?,visibility=?,expires_at=?,max_participants=?,event_time=?,location=?,contact=?,minimum_rating=?,maximum_rating=?,updated_at=current_timestamp
        where id=? and post_type='MEETUP' and status='PUBLISHED' and event_time>now()
        """, r.title(), r.content(), visibility(r.visibility()), sqlTimestamp(r.expiresAt()), r.maxParticipants(), sqlTimestamp(r.eventTime()), r.location(), r.contact(), r.minimumRating(), r.maximumRating(), id);
    if (changed != 1) throw new BusinessException(HttpStatus.CONFLICT, "PLAY_POST_NOT_OPEN", "play post is not open");
    notifyPlayParticipants(id, "约球安排已更新", "时间、地点或活动说明已更新，请核对最新安排。");
    return ApiResponse.ok(null);
  }

  @PostMapping({"/play-posts/{id}/participants", "/meetups/{id}/participants"})
  @Transactional
  ApiResponse<Void> joinPlayPost(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    var post = one("select id,post_type,status,max_participants,event_time,expires_at,visibility from community_posts where id=? and organization_id=? for update", id, org());
    if (!"MEETUP".equals(post.get("post_type")) || !"PUBLISHED".equals(playStatus(post)) || expired(post.get("expires_at"))
        || !(post.get("max_participants") instanceof Number)) throw playNotOpen();
    if (!visible(post,p)) throw new BusinessException(HttpStatus.FORBIDDEN,"PERMISSION_DENIED","仅正式成员可加入");
    if (joined(id, p.userId())) throw new BusinessException(HttpStatus.CONFLICT, "PLAY_ALREADY_JOINED", "你已加入约球");
    int max = ((Number) post.get("max_participants")).intValue();
    int count = jdbc.queryForObject("select count(*) from meetup_participants where post_id=?", Integer.class, id);
    if (count >= max) throw new BusinessException(HttpStatus.CONFLICT, "PLAY_POST_FULL", "play post is full");
    try {
      jdbc.update("insert into meetup_participants(id,post_id,user_id) values(?,?,?)", UUID.randomUUID(), id, p.userId());
    } catch (DuplicateKeyException e) {
      throw new BusinessException(HttpStatus.CONFLICT, "PLAY_ALREADY_JOINED", "already joined");
    }
    return ApiResponse.ok(null);
  }

  @DeleteMapping({"/play-posts/{id}/participants/me", "/meetups/{id}/participants/me"})
  @Transactional
  ApiResponse<Void> leavePlayPost(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    var rows = jdbc.queryForList(
        "select id from community_posts where id=? and post_type='MEETUP' and status<>'DELETED' and organization_id=? for update", id, org());
    if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "PLAY_POST_NOT_FOUND", "play post not found");
    jdbc.update("delete from meetup_participants where post_id=? and user_id=?", id, p.userId());
    return ApiResponse.ok(null);
  }

  @DeleteMapping({"/play-posts/{id}", "/meetups/{id}"})
  @Transactional
  ApiResponse<Void> cancelPlayPost(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    requireOwner(id, p.userId(), "MEETUP", "PLAY_POST_NOT_FOUND", "PLAY_POST_NOT_OWNER");
    int changed = jdbc.update("""
        update community_posts set status='CANCELLED',updated_at=now()
        where id=? and post_type='MEETUP' and status='PUBLISHED' and (event_time is null or event_time>now())
          and (expires_at is null or expires_at>now())
        """, id);
    if (changed != 1) throw playNotOpen();
    notifyPlayParticipants(id, "约球已取消", "发起人已取消这场约球，请勿按原安排前往。");
    return ApiResponse.ok(null);
  }

  @PostMapping({"/market-posts", "/marketplace"})
  @Transactional
  ApiResponse<Map<String, UUID>> market(@AuthenticationPrincipal AuthPrincipal p, @Valid @RequestBody Create r) {
    validateMarketImage(p.userId(), null, r);
    return create(p.userId(), "MARKETPLACE", "ON_SALE", r);
  }

  @PutMapping({"/market-posts/{id}", "/marketplace/{id}"})
  @Transactional
  ApiResponse<Void> updateMarket(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id, @Valid @RequestBody Create r) {
    requireOwner(id, p.userId(), "MARKETPLACE", "MARKET_POST_NOT_FOUND", "MARKET_POST_NOT_OWNER");
    validateMarketImage(p.userId(), id, r);
    validateRatingRange(r);
    int changed = jdbc.update("""
        update community_posts
        set title=?,content=?,visibility=?,expires_at=?,price=?,contact=?,
            market_image_id=coalesce(cast(? as uuid),market_image_id),updated_at=current_timestamp
        where id=? and post_type='MARKETPLACE' and status in ('ON_SALE','PUBLISHED')
        """, r.title(), r.content(), visibility(r.visibility()), sqlTimestamp(r.expiresAt()), r.price(), r.contact(), r.imageId(), id);
    if (changed != 1) throw new BusinessException(HttpStatus.CONFLICT, "MARKET_POST_SOLD", "sold post cannot be edited");
    return ApiResponse.ok(null);
  }

  @PostMapping({"/market-posts/{id}/mark-sold", "/marketplace/{id}/mark-sold"})
  @Transactional
  ApiResponse<Void> markSold(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    requireOwner(id, p.userId(), "MARKETPLACE", "MARKET_POST_NOT_FOUND", "MARKET_POST_NOT_OWNER");
    if (jdbc.update("update community_posts set status='SOLD',updated_at=current_timestamp where id=? and post_type='MARKETPLACE' and status in ('ON_SALE','PUBLISHED','SOLD')", id) != 1) throw postMissing();
    return ApiResponse.ok(null);
  }

  @DeleteMapping({"/market-posts/{id}", "/marketplace/{id}"})
  @Transactional
  ApiResponse<Void> removeMarketPost(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    requireOwner(id, p.userId(), "MARKETPLACE", "MARKET_POST_NOT_FOUND", "MARKET_POST_NOT_OWNER");
    if (jdbc.update("update community_posts set status='OFF_SHELF',updated_at=now() where id=? and post_type='MARKETPLACE' and status in ('ON_SALE','PUBLISHED','OFF_SHELF')",id) != 1) {
      throw new BusinessException(HttpStatus.CONFLICT,"MARKET_POST_SOLD","已售器材保留在历史记录中");
    }
    return ApiResponse.ok(null);
  }

  @PostMapping("/market-posts/{id}/relist")
  @Transactional
  ApiResponse<Void> relist(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    requireOwner(id, p.userId(), "MARKETPLACE", "MARKET_POST_NOT_FOUND", "MARKET_POST_NOT_OWNER");
    if (jdbc.update("update community_posts set status='ON_SALE',expires_at=null,updated_at=now() where id=? and status='OFF_SHELF'", id) != 1) {
      throw new BusinessException(HttpStatus.CONFLICT,"MARKET_POST_NOT_OFF_SHELF","只有已下架的在售信息可以重新上架");
    }
    return ApiResponse.ok(null);
  }

  @GetMapping("/play-posts/{id}/participants")
  ApiResponse<?> playParticipants(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    var post=jdbc.queryForList("select author_user_id from community_posts where id=? and post_type='MEETUP' and status<>'DELETED' and organization_id=?",id,org());
    if(post.isEmpty())throw postMissing();
    if(p==null||!p.userId().equals(post.getFirst().get("author_user_id")))
      throw new BusinessException(HttpStatus.FORBIDDEN,"PERMISSION_DENIED","仅发起人可以查看参与名单");
    return ApiResponse.ok(jdbc.queryForList("""
        select p.nickname,m.joined_at from meetup_participants m join user_profiles p on p.user_id=m.user_id
        where m.post_id=? order by m.joined_at,m.id
        """,id));
  }

  @GetMapping("/notifications")
  ApiResponse<?> notifications(@AuthenticationPrincipal AuthPrincipal p) {
    return ApiResponse.ok(jdbc.queryForList("select id,notification_type,title,content,read_at,created_at,related_type,related_id from notifications where user_id=? and organization_id=? order by created_at desc,id", p.userId(), OrganizationScope.current().id()));
  }

  @PostMapping("/notifications/{id}/read")
  ApiResponse<Void> read(@AuthenticationPrincipal AuthPrincipal p, @PathVariable UUID id) {
    if (jdbc.update("update notifications set read_at=coalesce(read_at,?) where id=? and user_id=? and organization_id=?", sqlTimestamp(Instant.now()), id, p.userId(), OrganizationScope.current().id()) == 0) {
      throw new BusinessException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "notification not found");
    }
    return ApiResponse.ok(null);
  }

  @PostMapping("/notifications/read-all")
  ApiResponse<Void> readAll(@AuthenticationPrincipal AuthPrincipal p) {
    jdbc.update("update notifications set read_at=? where user_id=? and organization_id=? and read_at is null", sqlTimestamp(Instant.now()), p.userId(), OrganizationScope.current().id());
    return ApiResponse.ok(null);
  }

  private ApiResponse<?> posts(String type, AuthPrincipal principal, boolean includeSold) {
    boolean canSeeMembersOnly = principal != null && activeMember(principal.userId());
    String statusFilter = includeSold ? "status in ('ON_SALE','SOLD','PUBLISHED')"
        : "MEETUP".equals(type) ? "status in ('PUBLISHED','CANCELLED')" : "status='PUBLISHED'";
    var posts = jdbc.queryForList("""
        select p.id,p.post_type,p.title,p.content,p.author_user_id,p.status,p.visibility,p.expires_at,p.max_participants,
               p.event_time,p.location,p.price,p.created_at,p.pinned_at,p.minimum_rating,p.maximum_rating,
               case when p.visibility='PUBLIC' and p.market_image_id is not null then '/public/market-images/' || p.market_image_id end image_url,
               (select count(*) from meetup_participants mp where mp.post_id=p.id) as participant_count
        from community_posts p
        where p.post_type=? and %s and (p.expires_at is null or p.expires_at>current_timestamp)
          and (p.visibility='PUBLIC' or ?) and p.organization_id=?
        order by case when p.post_type='MEETUP' and p.status='PUBLISHED' and p.event_time>now() then 0 else 1 end,
                 case when p.post_type='MEETUP' and p.status='PUBLISHED' and p.event_time>now() then p.event_time end,
                 p.pinned_at desc nulls last,p.created_at desc,p.id
        """.formatted(statusFilter), type, canSeeMembersOnly, org());
    if ("MEETUP".equals(type)) {
      Set<UUID> joined = principal == null ? Set.of() : new HashSet<>(jdbc.queryForList(
          """
          select m.post_id from meetup_participants m join community_posts p on p.id=m.post_id
          where m.user_id=? and p.organization_id=?
          """, UUID.class, principal.userId(), org()));
      return ApiResponse.ok(posts.stream().map(row -> {
        var view = new LinkedHashMap<>(row);
        view.put("status", playStatus(row));
        view.put("joined", joined.contains(row.get("id")));
        return view;
      }).toList());
    }
    return ApiResponse.ok(posts);
  }

  private ApiResponse<Map<String, UUID>> create(UUID user, String type, String status, Create r) {
    validateRatingRange(r);
    UUID id = UUID.randomUUID();
    jdbc.update("""
        insert into community_posts(id,post_type,title,content,author_user_id,status,visibility,expires_at,max_participants,event_time,location,contact,price,minimum_rating,maximum_rating,market_image_id,organization_id)
        values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """, id, type, r.title(), r.content(), user, status, visibility(r.visibility()), sqlTimestamp(r.expiresAt()), r.maxParticipants(), sqlTimestamp(r.eventTime()), r.location(), r.contact(), r.price(), r.minimumRating(), r.maximumRating(), "MARKETPLACE".equals(type) ? r.imageId() : null, org());
    return ApiResponse.ok(Map.of("id", id));
  }

  private void notifyPlayParticipants(UUID post, String title, String content) {
    var participants = jdbc.queryForList("select user_id from meetup_participants where post_id=?", UUID.class, post);
    for (UUID user : participants) jdbc.update("""
        insert into notifications(id,user_id,notification_type,title,content,related_type,related_id,organization_id)
        values (?,?,'PLAY_UPDATE',?,?,'PLAY',?,?)
        """, UUID.randomUUID(), user, title, content, post, org());
  }

  private static void validatePlay(Create r) {
    if (r.maxParticipants() == null || r.maxParticipants() < 1 || r.eventTime() == null
        || !r.eventTime().isAfter(Instant.now()) || r.location() == null || r.location().isBlank()) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", "请填写未来的约球时间、地点和人数");
    }
    validateRatingRange(r);
  }

  private static BusinessException invalidRatingRange() {
    return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", "建议水平的最低积分不能高于最高积分");
  }

  /** Shared by announcements, meetups and marketplace posts, because they all persist the same rating columns. */
  private static void validateRatingRange(Create r) {
    if (r.minimumRating() != null && r.maximumRating() != null && r.minimumRating() > r.maximumRating()) {
      throw invalidRatingRange();
    }
  }

  private void validateMarketImage(UUID owner, UUID post, Create r) {
    if (r.imageId() == null) return;
    var images = jdbc.queryForList("select id from market_images where id=? and owner_user_id=? and organization_id=? for update", r.imageId(), owner, org());
    var linked = jdbc.queryForList("select id from community_posts where market_image_id=?", UUID.class, r.imageId());
    if (!"PUBLIC".equals(visibility(r.visibility())) || images.isEmpty() || linked.stream().anyMatch(id -> !id.equals(post))) {
      throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MARKET_IMAGE", "请选择本人新上传的商品图片");
    }
  }

  private boolean visible(Map<String, Object> post, AuthPrincipal principal) {
    if (!"MEMBERS_ONLY".equals(post.get("visibility"))) return true;
    return principal != null && activeMember(principal.userId());
  }

  private boolean activeMember(UUID user) {
    if (OrganizationScope.current().legacy())
      return jdbc.queryForList("select id from memberships where user_id=? and status='ACTIVE'", user).size() == 1;
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from org_memberships where organization_id=? and user_id=? and left_at is null)",Boolean.class,org(),user));
  }

  private void requireOwner(UUID id, UUID user, String type, String missingCode, String ownerCode) {
    var rows = jdbc.queryForList("select author_user_id from community_posts where id=? and post_type=? and status<>'DELETED' and organization_id=? for update", id, type, org());
    if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, missingCode, "post not found");
    if (!user.equals(rows.getFirst().get("author_user_id"))) throw new BusinessException(HttpStatus.FORBIDDEN, ownerCode, "not post owner");
  }

  private boolean joined(UUID post, UUID user) {
    return !jdbc.queryForList("select id from meetup_participants where post_id=? and user_id=?",post,user).isEmpty();
  }

  private static String playStatus(Map<String,Object> post) {
    String status = (String) post.get("status");
    return "PUBLISHED".equals(status) && expired(post.get("event_time")) ? "ENDED" : status;
  }

  private static boolean expired(Object time) {
    return time instanceof Timestamp ts && !ts.toInstant().isAfter(Instant.now());
  }

  private static BusinessException postMissing() {
    return new BusinessException(HttpStatus.NOT_FOUND,"COMMUNITY_POST_NOT_FOUND","内容不存在或已下架");
  }

  private Map<String, Object> one(String sql, Object... args) {
    var rows = jdbc.queryForList(sql, args);
    if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "COMMUNITY_POST_NOT_FOUND", "post not found");
    return rows.getFirst();
  }

  private static BusinessException playNotOpen() {
    return new BusinessException(HttpStatus.CONFLICT, "PLAY_POST_NOT_OPEN", "play post is not open");
  }

  private static String visibility(String value) {
    return "MEMBERS_ONLY".equals(value) ? "MEMBERS_ONLY" : "PUBLIC";
  }
  private static UUID org() { return OrganizationScope.current().id(); }

  private static Timestamp sqlTimestamp(Instant value) {
    return value == null ? null : Timestamp.from(value);
  }

  public record Create(
      @NotBlank @Size(max = 160) String title,
      @NotBlank @Size(max = 5000) String content,
      String visibility,
      Instant expiresAt,
      @Min(1) Integer maxParticipants,
      Instant eventTime,
      @Size(max = 200) String location,
      @Size(max = 120) String contact,
      @Size(max = 60) String price,
      @Min(400) Integer minimumRating,
      @Min(400) Integer maximumRating,
      UUID imageId) {
    public Create(String title, String content, String visibility, Instant expiresAt, Integer maxParticipants,
                  Instant eventTime, String location, String contact, String price) {
      this(title, content, visibility, expiresAt, maxParticipants, eventTime, location, contact, price, null, null, null);
    }
  }
}
