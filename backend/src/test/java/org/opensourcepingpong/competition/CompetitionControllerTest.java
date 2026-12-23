package org.opensourcepingpong.competition;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.opensourcepingpong.organization.OrganizationScope;
import org.opensourcepingpong.rating.RatingSettlementService;
import org.springframework.jdbc.core.JdbcTemplate;

class CompetitionControllerTest {
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final AuthorizationService auth = mock(AuthorizationService.class);
  private final ScheduleService schedules = mock(ScheduleService.class);
  private final RatingSettlementService ratings = mock(RatingSettlementService.class);
  private final UUID user = UUID.randomUUID(), competition = UUID.randomUUID();
  private final AuthPrincipal principal = new AuthPrincipal(user, "test");
  private CompetitionController controller;

  @BeforeEach void setup() { controller = new CompetitionController(jdbc, auth, schedules, ratings); }

  @Test void publicCompetitionListExcludesDrafts() {
    when(jdbc.queryForList(contains("status<>'DRAFT'"), eq(OrganizationScope.LEGACY_ID))).thenReturn(List.of());

    controller.list();

    verify(jdbc).queryForList(contains("status<>'DRAFT'"), eq(OrganizationScope.LEGACY_ID));
  }

  @Test void publicGroupsExcludeDraftsAndDraftCancellations() {
    when(jdbc.queryForList(contains("c.status<>'DRAFT'"), eq(competition))).thenReturn(List.of());

    controller.groups(competition);

    verify(jdbc).queryForList(contains("from competitions c"), eq(competition));
    verify(jdbc).queryForList(contains("status<>'DRAFT' and not c.cancelled_from_draft"), eq(competition));
  }

  @Test void publicCompetitionDetailExcludesDrafts() {
    when(jdbc.queryForList(contains("status<>'DRAFT'"), eq(competition))).thenReturn(List.of());

    assertEquals("COMPETITION_NOT_FOUND", assertThrows(BusinessException.class,
        () -> controller.detail(competition)).code());

    verify(jdbc).queryForList(contains("status<>'DRAFT'"), eq(competition));
  }

  @Test void rejectsInvalidCompetitionTimesBeforeInsert() {
    Instant now = Instant.now();
    var request = new CompetitionController.Create("Test", null, CompetitionType.RATED,
        CompetitionFormat.SINGLE_ELIMINATION, "PUBLIC", false, 8, 5, "Gym",
        now, now.plusSeconds(7200), now.plusSeconds(3600), null);
    assertEquals("VALIDATION_ERROR", assertThrows(BusinessException.class,
        () -> controller.create(principal, request)).code());
    verify(jdbc, never()).update(startsWith("insert into competitions"), any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  @Test void closeRequiresTwoApprovedEntries() {
    when(jdbc.queryForList(contains("for update"), eq(competition)))
        .thenReturn(List.of(Map.of("status", "REGISTRATION")));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(1);
    assertEquals("COMPETITION_INSUFFICIENT_PARTICIPANTS", assertThrows(BusinessException.class,
        () -> controller.close(principal, competition)).code());
    verify(jdbc, never()).update(startsWith("update competitions set status='ARRANGING'"), any(), any());
  }

  @Test void fullCompetitionRejectsRegistration() {
    Map<String,Object> row = new HashMap<>();
    row.put("status", "REGISTRATION"); row.put("max_participants", 2);
    row.put("registration_requires_review", false); row.put("registration_scope", "PUBLIC");
    row.put("registration_start", Timestamp.from(Instant.now().minusSeconds(3600)));
    row.put("registration_end", Timestamp.from(Instant.now().plusSeconds(3600)));
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(2);
    assertEquals("COMPETITION_FULL", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
  }

  @Test void managerPermissionIsRequiredForClosing() {
    doThrow(new BusinessException(org.springframework.http.HttpStatus.FORBIDDEN,"PERMISSION_DENIED","forbidden"))
        .when(auth).require(user, Permission.COMPETITION_MANAGE);
    assertEquals("PERMISSION_DENIED", assertThrows(BusinessException.class,
        () -> controller.close(principal, competition)).code());
    verifyNoInteractions(jdbc);
  }

  @Test void registrationAfterDeadlineReturnsBusinessError() {
    Map<String,Object> row = openRow();
    row.put("registration_end", Timestamp.from(Instant.now().minusSeconds(60)));
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));

    assertEquals("COMPETITION_REGISTRATION_CLOSED", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
    verify(jdbc, never()).update(startsWith("insert into competition_entries"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  @Test void duplicateRegistrationReturnsBusinessError() {
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(openRow()));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(0);
    doThrow(new org.springframework.dao.DuplicateKeyException("duplicate"))
        .when(jdbc).update(startsWith("insert into competition_entries"),
            any(org.springframework.jdbc.core.PreparedStatementSetter.class));

    assertEquals("COMPETITION_ALREADY_REGISTERED", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
  }

  @Test void alreadyRegisteredUserOnFullCompetitionGetsAlreadyRegistered() {
    Map<String,Object> row = openRow();
    row.put("max_participants", 2);
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForList(startsWith("select status from competition_entries"), eq(String.class), eq(competition), eq(user)))
        .thenReturn(List.of("APPROVED"));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(2);

    assertEquals("COMPETITION_ALREADY_REGISTERED", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
    verify(jdbc, never()).update(startsWith("insert into competition_entries"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  @Test void pendingRegistrationOnFullCompetitionGetsAlreadyRegistered() {
    Map<String,Object> row = openRow();
    row.put("max_participants", 2);
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForList(startsWith("select status from competition_entries"), eq(String.class), eq(competition), eq(user)))
        .thenReturn(List.of("PENDING"));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(2);

    assertEquals("COMPETITION_ALREADY_REGISTERED", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
  }

  @Test void cancelledEntryOnFullCompetitionStillReportsFull() {
    Map<String,Object> row = openRow();
    row.put("max_participants", 2);
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForList(startsWith("select status from competition_entries"), eq(String.class), eq(competition), eq(user)))
        .thenReturn(List.of("CANCELLED"));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(2);

    assertEquals("COMPETITION_FULL", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
  }

  @Test void rejectedEntryOnFullCompetitionStillReportsAlreadyRegistered() {
    Map<String,Object> row = openRow();
    row.put("max_participants", 2);
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForList(startsWith("select status from competition_entries"), eq(String.class), eq(competition), eq(user)))
        .thenReturn(List.of("REJECTED"));

    var error = assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null));

    assertEquals("COMPETITION_ALREADY_REGISTERED", error.code());
    assertEquals(org.springframework.http.HttpStatus.CONFLICT, error.status());
    assertEquals("你已提交报名", error.getMessage());
    verify(jdbc, never()).update(startsWith("insert into competition_entries"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  @Test void alreadyRegisteredUserOnOpenCompetitionSkipsQuotaCheck() {
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(openRow()));
    when(jdbc.queryForList(startsWith("select status from competition_entries"), eq(String.class), eq(competition), eq(user)))
        .thenReturn(List.of("APPROVED"));

    var error = assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null));

    assertEquals("COMPETITION_ALREADY_REGISTERED", error.code());
    verify(jdbc, never()).queryForObject(contains("count(*)"), eq(Integer.class), eq(competition));
    verify(jdbc, never()).update(startsWith("insert into competition_entries"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  @Test void alreadyRegisteredUserSkipsMembershipScopeCheck() {
    Map<String,Object> row = openRow();
    row.put("registration_scope", "MEMBERS_ONLY");
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForList(startsWith("select status from competition_entries"), eq(String.class), eq(competition), eq(user)))
        .thenReturn(List.of("APPROVED"));

    assertEquals("COMPETITION_ALREADY_REGISTERED", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
    verify(jdbc, never()).queryForObject(startsWith("select count(*) from memberships"),
        eq(Integer.class), eq(user));
  }

  @Test void alreadyRegisteredExamEntrantWithoutIdentityGetsAlreadyRegistered() {
    Map<String,Object> row = openRow();
    row.put("competition_type", "EXAM");
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForList(startsWith("select status from competition_entries"), eq(String.class), eq(competition), eq(user)))
        .thenReturn(List.of("APPROVED"));

    assertEquals("COMPETITION_ALREADY_REGISTERED", assertThrows(BusinessException.class,
        () -> controller.enter(principal, competition, null)).code());
  }

  @Test void withdrawalAfterDeadlineReturnsBusinessError() {
    Map<String,Object> row = openRow();
    row.put("registration_end", Timestamp.from(Instant.now().minusSeconds(60)));
    when(jdbc.queryForList(startsWith("select status,registration_start"), eq(competition)))
        .thenReturn(List.of(row));

    assertEquals("COMPETITION_REGISTRATION_CLOSED", assertThrows(BusinessException.class,
        () -> controller.leave(principal, competition)).code());
    verify(jdbc, never()).update(startsWith("update competition_entries set status='CANCELLED'"), any(), any());
  }

  @Test void withdrawalBeforeDeadlineDeletesTheEntry() {
    when(jdbc.queryForList(startsWith("select status,registration_start"), eq(competition)))
        .thenReturn(List.of(openRow()));
    when(jdbc.update(startsWith("update competition_entries set status='CANCELLED'"), eq(competition), eq(user))).thenReturn(1);

    controller.leave(principal, competition);

    verify(jdbc).update(startsWith("update competition_entries set status='CANCELLED'"), eq(competition), eq(user));
  }

  @Test void updateRejectsQuotaBelowActiveEntries() {
    when(jdbc.queryForList(startsWith("select status,registration_scope,competition_type,"), eq(competition)))
        .thenReturn(List.of(Map.of("status", "REGISTRATION", "registration_scope", "PUBLIC",
            "competition_type", "DAILY", "format", "SINGLE_ELIMINATION", "best_of", 3, "version", 0L)));
    when(jdbc.queryForObject(startsWith("select count(*) from competition_entries"),
        eq(Integer.class), eq(competition))).thenReturn(5);
    Instant now = Instant.now();
    var request = new CompetitionController.Create("Test", null, CompetitionType.DAILY,
        CompetitionFormat.SINGLE_ELIMINATION, "PUBLIC", false, 3, 3, "Gym",
        now, now.plusSeconds(3600), now.plusSeconds(7200), 0L);

    assertEquals("COMPETITION_CAPACITY_BELOW_ENTRIES", assertThrows(BusinessException.class,
        () -> controller.update(principal, competition, request)).code());
    verify(jdbc, never()).update(startsWith("update competitions set title=?"), any(Object[].class));
  }

  @Test void updateRejectsMembersOnlyScopeWhenNonMemberRegistrationsExist() {
    when(jdbc.queryForList(startsWith("select status,registration_scope,competition_type,"), eq(competition)))
        .thenReturn(List.of(Map.of("status", "REGISTRATION", "registration_scope", "PUBLIC",
            "competition_type", "DAILY", "format", "SINGLE_ELIMINATION", "best_of", 3, "version", 0L)));
    when(jdbc.queryForObject(startsWith("select count(*) from competition_entries where"),
        eq(Integer.class), eq(competition))).thenReturn(1);
    when(jdbc.queryForObject(startsWith("select count(*) from competition_entries e"),
        eq(Integer.class), eq(competition), eq(OrganizationScope.LEGACY_ID))).thenReturn(1);
    Instant now = Instant.now();
    var request = new CompetitionController.Create("Test", null, CompetitionType.DAILY,
        CompetitionFormat.SINGLE_ELIMINATION, "MEMBERS_ONLY", false, 8, 3, "Gym",
        now, now.plusSeconds(3600), now.plusSeconds(7200), 0L);

    assertEquals("COMPETITION_SCOPE_CHANGE_BLOCKED", assertThrows(BusinessException.class,
        () -> controller.update(principal, competition, request)).code());
    verify(jdbc, never()).update(startsWith("update competitions set title=?"), any(Object[].class));
  }

  @Test void updateAllowsMembersOnlyScopeWithoutNonMemberRegistrations() {
    when(jdbc.queryForList(startsWith("select status,registration_scope,competition_type,"), eq(competition)))
        .thenReturn(List.of(Map.of("status", "REGISTRATION", "registration_scope", "PUBLIC",
            "competition_type", "DAILY", "format", "SINGLE_ELIMINATION", "best_of", 3, "version", 0L)));
    when(jdbc.queryForObject(startsWith("select count(*) from competition_entries where"),
        eq(Integer.class), eq(competition))).thenReturn(1);
    when(jdbc.queryForObject(startsWith("select count(*) from competition_entries e"),
        eq(Integer.class), eq(competition))).thenReturn(0);
    when(jdbc.update(startsWith("update competitions set title=?"), any(Object[].class))).thenReturn(1);
    Instant now = Instant.now();
    var request = new CompetitionController.Create("Test", null, CompetitionType.DAILY,
        CompetitionFormat.SINGLE_ELIMINATION, "MEMBERS_ONLY", false, 8, 3, "Gym",
        now, now.plusSeconds(3600), now.plusSeconds(7200), 0L);

    controller.update(principal, competition, request);

    verify(jdbc).update(startsWith("update competitions set title=?"), any(Object[].class));
  }

  @Test void approvingEntryRejectsWhenApprovedQuotaIsReached() {
    UUID entryId = UUID.randomUUID();
    when(jdbc.queryForList(contains("for update of c"), eq(entryId))).thenReturn(List.of(
        Map.of("status", "PENDING", "competition_status", "REGISTRATION",
            "competition_id", competition, "max_participants", 8)));
    when(jdbc.queryForObject(startsWith("select count(*) from competition_entries where competition_id=?"),
        eq(Integer.class), eq(competition))).thenReturn(8);

    assertEquals("COMPETITION_FULL", assertThrows(BusinessException.class,
        () -> controller.approveEntry(principal, entryId)).code());
    verify(jdbc, never()).update(startsWith("update competition_entries e set status=?"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  @Test void rejectingPendingEntryUpdatesRoster() {
    UUID entryId = UUID.randomUUID();
    when(jdbc.queryForList(contains("for update of c"), eq(entryId))).thenReturn(List.of(
        Map.of("status", "PENDING", "competition_status", "REGISTRATION",
            "competition_id", competition, "max_participants", 8)));
    when(jdbc.update(startsWith("update competition_entries e set status=?"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class))).thenReturn(1);

    controller.rejectEntry(principal, entryId);

    verify(jdbc).update(startsWith("update competition_entries e set status=?"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  @Test void directApprovalStoresApprovedAtSoTheRosterKeepsItsTimeline() throws Exception {
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(openRow()));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(0);
    var setter = org.mockito.ArgumentCaptor.forClass(org.springframework.jdbc.core.PreparedStatementSetter.class);

    controller.enter(principal, competition, null);

    verify(jdbc).update(startsWith("insert into competition_entries"), setter.capture());
    var statement = mock(java.sql.PreparedStatement.class);
    setter.getValue().setValues(statement);
    verify(statement).setString(4, "APPROVED");
    verify(statement).setTimestamp(eq(6), any(Timestamp.class));
  }

  @Test void pendingRegistrationKeepsApprovedAtEmpty() throws Exception {
    Map<String,Object> row = openRow();
    row.put("registration_requires_review", true);
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(0);
    var setter = org.mockito.ArgumentCaptor.forClass(org.springframework.jdbc.core.PreparedStatementSetter.class);

    controller.enter(principal, competition, null);

    verify(jdbc).update(startsWith("insert into competition_entries"), setter.capture());
    var statement = mock(java.sql.PreparedStatement.class);
    setter.getValue().setValues(statement);
    verify(statement).setString(4, "PENDING");
    verify(statement).setNull(6, java.sql.Types.TIMESTAMP);
  }

  @Test void resumingACancelledEntryRestoresApprovedAtForDirectApproval() {
    Map<String,Object> row = openRow();
    when(jdbc.queryForList(contains("for update"), eq(competition))).thenReturn(List.of(row));
    when(jdbc.queryForObject(contains("count(*)"), eq(Integer.class), eq(competition))).thenReturn(0);
    when(jdbc.update(startsWith("update competition_entries set status=?"), any(Object[].class))).thenReturn(1);

    controller.enter(principal, competition, null);

    verify(jdbc).update(startsWith("update competition_entries set status=?"),
        eq("APPROVED"), any(Timestamp.class), isNull(), isNull(), eq(competition), eq(user));
    verify(jdbc, never()).update(startsWith("insert into competition_entries"),
        any(org.springframework.jdbc.core.PreparedStatementSetter.class));
  }

  private static Map<String,Object> openRow() {
    Map<String,Object> row = new HashMap<>();
    row.put("status", "REGISTRATION");
    row.put("max_participants", 8);
    row.put("registration_requires_review", false);
    row.put("registration_scope", "PUBLIC");
    row.put("registration_start", Timestamp.from(Instant.now().minusSeconds(3600)));
    row.put("registration_end", Timestamp.from(Instant.now().plusSeconds(3600)));
    return row;
  }
  @Test void myEntryReturnsCurrentUserRegistration() {
    Map<String,Object> entry = new HashMap<>();
    entry.put("id", UUID.randomUUID()); entry.put("user_id", user); entry.put("status", "PENDING");
    when(jdbc.queryForList(contains("competition_entries"), eq(competition), eq(user)))
        .thenReturn(List.of(entry));
    assertEquals(entry, controller.myEntry(principal, competition).data());
  }

  @Test void myEntryIsNullWhenUserHasNotRegistered() {
    when(jdbc.queryForList(contains("competition_entries"), eq(competition), eq(user)))
        .thenReturn(List.of());
    assertNull(controller.myEntry(principal, competition).data());
  }

  @Test void anonymousRequestForMyEntryNeverQueriesDatabase() {
    assertNull(controller.myEntry(null, competition).data());
    verifyNoInteractions(jdbc);
  }

  @Test void myEntryOnlyReadsCurrentUserRows() {
    when(jdbc.queryForList(contains("competition_entries"), eq(competition), eq(user))).thenReturn(List.of());
    controller.myEntry(principal, competition);
    verify(jdbc).queryForList(contains("user_id=?"), eq(competition), eq(user));
  }
}
