package org.opensourcepingpong.competition;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.competition.algorithm.SingleEliminationBracketGenerator;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.springframework.jdbc.core.JdbcTemplate;

class ScheduleServiceTest {
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final AuthorizationService auth = mock(AuthorizationService.class);
  private final ScheduleService service = new ScheduleService(jdbc, auth);
  private final UUID manager = UUID.randomUUID(), competition = UUID.randomUUID();

  @Test void thirteenPlayerPreviewHasThreeByesAndDoesNotPersist() {
    when(jdbc.queryForList(startsWith("select format,status"), eq(competition)))
        .thenReturn(List.of(Map.of("format", "SINGLE_ELIMINATION", "status", "ARRANGING")));
    var users = players(13);
    when(jdbc.queryForList(startsWith("select user_id"), eq(UUID.class), eq(competition))).thenReturn(users);
    var first = service.preview(manager, competition, 42);
    var second = service.preview(manager, competition, 42);
    assertEquals(first, second);
    assertEquals(13, first.get("participantCount"));
    var matches = (List<Map<String,Object>>) first.get("matches");
    assertEquals(15, matches.size());
    assertEquals(3, matches.stream().filter(row -> Boolean.TRUE.equals(row.get("bye"))).count());
    verify(auth, atLeastOnce()).require(manager, Permission.COMPETITION_MANAGE);
    verify(jdbc, never()).update(anyString(), any(Object[].class));
  }

  @Test void fourPlayerRoundRobinPreviewHasSixMatches() {
    when(jdbc.queryForList(startsWith("select format,status"), eq(competition)))
        .thenReturn(List.of(Map.of("format", "ROUND_ROBIN", "status", "ARRANGING")));
    when(jdbc.queryForList(startsWith("select user_id"), eq(UUID.class), eq(competition))).thenReturn(players(4));
    var preview = service.preview(manager, competition, 42);
    var matches = (List<Map<String, Object>>) preview.get("matches");
    assertEquals(6, matches.size());
    assertEquals(List.of(1, 2, 3, 4, 5, 6), matches.stream().map(row -> row.get("match")).toList());
  }

  @Test void previewRejectsWrongState() {
    when(jdbc.queryForList(startsWith("select format,status"), eq(competition)))
        .thenReturn(List.of(Map.of("format", "ROUND_ROBIN", "status", "READY")));
    assertEquals("COMPETITION_INVALID_STATE", assertThrows(BusinessException.class,
        () -> service.preview(manager, competition, 42)).code());
  }

  @Test void arrangeRejectsWrongStateAndDoesNotPersist() {
    when(jdbc.queryForList(startsWith("select format,best_of,status"), eq(competition)))
        .thenReturn(List.of(Map.of("format", "ROUND_ROBIN", "best_of", 3, "status", "READY")));

    assertEquals("COMPETITION_INVALID_STATE", assertThrows(BusinessException.class,
        () -> service.arrange(manager, competition, 42)).code());
    verify(jdbc, never()).update(anyString(), any(Object[].class));
  }

  @Test void arrangeRejectsCompetitionThatAlreadyHasAStage() {
    when(jdbc.queryForList(startsWith("select format,best_of,status"), eq(competition)))
        .thenReturn(List.of(Map.of("format", "ROUND_ROBIN", "best_of", 3, "status", "ARRANGING")));
    when(jdbc.queryForObject(startsWith("select count(*) from competition_stages"),
        eq(Integer.class), eq(competition))).thenReturn(1);

    assertEquals("COMPETITION_INVALID_STATE", assertThrows(BusinessException.class,
        () -> service.arrange(manager, competition, 42)).code());
    verify(jdbc, never()).update(anyString(), any(Object[].class));
  }

  @Test void knockoutArrangementValidatesBracketAndPersistsParticipantSeeds() {
    List<UUID> participants = players(4);
    when(jdbc.queryForList(startsWith("select format,best_of,status"), eq(competition)))
        .thenReturn(List.of(Map.of("format", "SINGLE_ELIMINATION", "best_of", 3, "status", "ARRANGING")));
    when(jdbc.queryForObject(startsWith("select count(*) from competition_stages"),
        eq(Integer.class), eq(competition))).thenReturn(0);
    when(jdbc.queryForList(startsWith("select user_id from competition_entries"), eq(UUID.class), eq(competition)))
        .thenReturn(participants);

    service.arrange(manager, competition, 2026L);

    var expectedSlots = SingleEliminationBracketGenerator.arrange(participants, 2026L);
    verify(jdbc, times(4)).update(startsWith("update competition_entries set seed_number"), any(Object[].class));
    for (int slot = 0; slot < expectedSlots.size(); slot++) {
      verify(jdbc).update("update competition_entries set seed_number=? where competition_id=? and user_id=?",
          slot + 1, competition, expectedSlots.get(slot));
    }
    verify(jdbc).update(startsWith("update competitions set status=?"), eq("READY"), eq(2026L), any(), eq(competition));
  }

  @Test void startRejectsCompetitionBeforeReady() {
    when(jdbc.queryForList(startsWith("select status from competitions"), eq(competition)))
        .thenReturn(List.of(Map.of("status", "REGISTRATION")));

    assertEquals("COMPETITION_INVALID_STATE", assertThrows(BusinessException.class,
        () -> service.start(manager, competition)).code());
  }

  @Test void confirmingRejectsWhenMatchesRemainIncomplete() {
    when(jdbc.queryForList(startsWith("select status from competitions"), eq(competition)))
        .thenReturn(List.of(Map.of("status", "RUNNING")));
    when(jdbc.queryForMap(contains("filter (where status<>'COMPLETED')"), eq(competition)))
        .thenReturn(Map.of("total", 6L, "pending", 2L));

    assertEquals("COMPETITION_MATCHES_INCOMPLETE", assertThrows(BusinessException.class,
        () -> service.confirming(manager, competition)).code());
  }

  private static List<UUID> players(int count) {
    List<UUID> users = new ArrayList<>();
    for (int i = 0; i < count; i++) users.add(new UUID(0, i + 1));
    return users;
  }
}
