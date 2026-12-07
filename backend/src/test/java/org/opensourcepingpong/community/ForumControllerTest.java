package org.opensourcepingpong.community;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

class ForumControllerTest {
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final AuthorizationService authorization = mock(AuthorizationService.class);
  private final ForumController forum = new ForumController(jdbc, authorization);
  private final UUID userId = UUID.randomUUID();
  private final UUID postId = UUID.randomUUID();
  private final AuthPrincipal user = new AuthPrincipal(userId, "user");

  @Test
  void categoryPageOnlyIncludesPublishedPostsAndUsesStableOrdering() {
    when(jdbc.queryForObject(contains("status='PUBLISHED' and category=?"), eq(Long.class), eq("训练")))
        .thenReturn(21L);

    var page = forum.posts("训练", 2, 20).data();

    assertEquals(21L, page.total());
    assertEquals(2L, page.pages());
    verify(jdbc).queryForList(contains("order by created_at desc, id desc limit ? offset ?"),
        eq("训练"), eq(20), eq(20L));
  }

  @Test
  void emptyResultKeepsSinglePageInPaginationContract() {
    when(jdbc.queryForObject(contains("status='PUBLISHED'"), eq(Long.class), any(Object[].class))).thenReturn(0L);

    var page = forum.posts(null, 1, 20).data();

    assertEquals(0L, page.total());
    assertEquals(1L, page.pages());
  }

  @Test
  void missingOrModeratedPostIsUnavailableToDetailAndCommentList() {
    assertEquals("FORUM_POST_NOT_FOUND", assertThrows(BusinessException.class, () -> forum.post(postId)).code());
    assertEquals("FORUM_POST_NOT_FOUND",
        assertThrows(BusinessException.class, () -> forum.comments(postId, 1, 20)).code());
    verify(jdbc).queryForList(endsWith("where id=? and status='PUBLISHED'"), eq(postId));
    verify(jdbc, never()).queryForObject(contains("forum_comments"), eq(Long.class), any(Object[].class));
  }

  @Test
  void nonAuthorCannotEditOrDeletePost() {
    publishedPost(UUID.randomUUID());

    assertEquals("PERMISSION_DENIED", assertThrows(BusinessException.class,
        () -> forum.editPost(user, postId, new ForumController.PostInput("训练", "标题", "正文"))).code());
    assertEquals("PERMISSION_DENIED", assertThrows(BusinessException.class,
        () -> forum.deletePost(user, postId)).code());
    verify(jdbc, never()).update(anyString(), any(Object[].class));
  }

  @Test
  void deletingAnotherUsersCommentRequiresModerationPermission() {
    publishedPost(userId);
    UUID commentId = UUID.randomUUID();
    when(jdbc.queryForList(contains("where id=? and post_id=?"), eq(commentId), eq(postId)))
        .thenReturn(List.of(Map.of("author_user_id", UUID.randomUUID())));
    doThrow(new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "denied"))
        .when(authorization).require(userId, Permission.FORUM_MODERATE);

    assertEquals("PERMISSION_DENIED",
        assertThrows(BusinessException.class, () -> forum.deleteComment(user, postId, commentId)).code());
    verify(jdbc, never()).update(anyString(), any(Object[].class));
  }

  @Test
  void myReportExposesReviewFieldsAndAbsenceReturnsNull() {
    UUID reportId = UUID.randomUUID();
    when(jdbc.queryForList(contains("from forum_reports where post_id=? and reporter_user_id=?"),
        eq(postId), eq(userId))).thenReturn(List.of(Map.of(
        "id", reportId, "post_id", postId, "status", "HIDDEN",
        "review_note", "已核实", "reviewed_by", UUID.randomUUID())));

    var found = forum.myReport(user, postId).data();

    assertEquals(reportId, found.get("id"));
    assertEquals("已核实", found.get("review_note"));
    assertTrue(found.containsKey("reviewed_by"));

    when(jdbc.queryForList(contains("from forum_reports where post_id=? and reporter_user_id=?"),
        eq(postId), eq(userId))).thenReturn(List.of());
    assertNull(forum.myReport(user, postId).data());
  }

  @Test
  void repeatedReportReturnsConflict() {
    publishedPost(UUID.randomUUID());
    assertEquals("FORUM_REPORT_DUPLICATE", assertThrows(BusinessException.class,
        () -> forum.report(user, postId, new ForumController.ReportInput("不当内容"))).code());
    verify(jdbc).update(contains("on conflict (post_id, reporter_user_id) do nothing"),
        any(UUID.class), eq(postId), eq(userId), eq("不当内容"));
  }

  @Test
  void moderatorCanHidePostAndLeaveAuditTrail() {
    UUID reportId = UUID.randomUUID();
    when(jdbc.queryForList(contains("from forum_reports where id=? for update"), eq(reportId)))
        .thenReturn(List.of(Map.of("post_id", postId, "status", "PENDING")));

    forum.review(user, reportId, new ForumController.ReviewInput(ForumController.ReviewAction.HIDE, "已确认"));

    verify(authorization).require(userId, Permission.FORUM_MODERATE);
    verify(jdbc).update(contains("status='HIDDEN'"), eq(postId));
    verify(jdbc).update(contains("reviewed_by=?"), eq("HIDDEN"), eq(userId), eq("已确认"), eq(reportId));
    verify(jdbc).update(contains("insert into audit_logs"), any(UUID.class), eq(userId),
        eq("FORUM_REPORT_HIDDEN"), eq("FORUM_REPORT"), eq(reportId), eq("已确认"));
  }

  @Test
  void reportSummaryRequiresModerationPermission() {
    doThrow(new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "denied"))
        .when(authorization).require(userId, Permission.FORUM_MODERATE);

    assertEquals("PERMISSION_DENIED",
        assertThrows(BusinessException.class, () -> forum.reportSummary(user)).code());
    verify(jdbc, never()).queryForObject(anyString(), eq(Long.class), any(Object[].class));
  }

  @Test
  void reportSummaryCountsAllThreeStatuses() {
    when(jdbc.queryForObject(contains("where status=?"), eq(Long.class), eq("PENDING"))).thenReturn(3L);
    when(jdbc.queryForObject(contains("where status=?"), eq(Long.class), eq("HIDDEN"))).thenReturn(5L);
    when(jdbc.queryForObject(contains("where status=?"), eq(Long.class), eq("DISMISSED"))).thenReturn(2L);

    var summary = forum.reportSummary(user).data();

    verify(authorization).require(userId, Permission.FORUM_MODERATE);
    assertEquals(3L, summary.get("PENDING"));
    assertEquals(5L, summary.get("HIDDEN"));
    assertEquals(2L, summary.get("DISMISSED"));
  }

  @Test
  void reviewedReportCannotBeReviewedAgain() {
    UUID reportId = UUID.randomUUID();
    when(jdbc.queryForList(contains("from forum_reports where id=? for update"), eq(reportId)))
        .thenReturn(List.of(Map.of("post_id", postId, "status", "HIDDEN")));

    assertEquals("FORUM_REPORT_ALREADY_REVIEWED", assertThrows(BusinessException.class,
        () -> forum.review(user, reportId,
            new ForumController.ReviewInput(ForumController.ReviewAction.DISMISS, "重复处理"))).code());
    verify(jdbc, never()).update(contains("insert into audit_logs"), any(Object[].class));
  }

  @Test
  void reviewedReportCanBeAppealedOnce() {
    UUID reportId = UUID.randomUUID();
    when(jdbc.queryForList(contains("where post_id=? and reporter_user_id=? for update"), eq(postId), eq(userId)))
        .thenReturn(List.of(Map.of("id", reportId, "status", "HIDDEN", "appeal_status", "NONE")));

    forum.appeal(user, postId, new ForumController.AppealInput("内容被误判，申请复核"));

    verify(jdbc).update(contains("appeal_status='PENDING'"), eq("内容被误判，申请复核"), eq(reportId));
    verify(jdbc).update(contains("insert into audit_logs"), any(UUID.class), eq(userId),
        eq("FORUM_REPORT_APPEAL"), eq("FORUM_REPORT"), eq(reportId), anyString());
  }

  @Test
  void duplicateAppealIsRejected() {
    UUID reportId = UUID.randomUUID();
    when(jdbc.queryForList(contains("where post_id=? and reporter_user_id=? for update"), eq(postId), eq(userId)))
        .thenReturn(List.of(Map.of("id", reportId, "status", "HIDDEN", "appeal_status", "PENDING")));

    assertEquals("FORUM_APPEAL_DUPLICATE", assertThrows(BusinessException.class,
        () -> forum.appeal(user, postId, new ForumController.AppealInput("再次申诉"))).code());
  }

  @Test
  void approvedAppealRestoresHiddenPost() {
    UUID reportId = UUID.randomUUID();
    when(jdbc.queryForList(contains("select id, post_id, appeal_status, status"), eq(reportId)))
        .thenReturn(List.of(Map.of("id", reportId, "post_id", postId, "appeal_status", "PENDING", "status", "HIDDEN")));

    forum.reviewAppeal(user, reportId,
        new ForumController.AppealReviewInput(ForumController.AppealAction.APPROVE, "复核后恢复"));

    verify(authorization).require(userId, Permission.FORUM_MODERATE);
    verify(jdbc).update(contains("set status='PUBLISHED'"), eq(postId));
    verify(jdbc).update(contains("appeal_status='APPROVED'"), eq("复核后恢复"), eq(reportId));
  }

  private void publishedPost(UUID author) {
    when(jdbc.queryForList(contains("status='PUBLISHED' for update"), eq(postId)))
        .thenReturn(List.of(Map.of("author_user_id", author)));
  }
}
