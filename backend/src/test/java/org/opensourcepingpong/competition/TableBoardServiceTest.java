package org.opensourcepingpong.competition;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Sprint 5 · 裁判球台看板：分组、排序与只读约束。 */
class TableBoardServiceTest {
  private static final Instant T0 = Instant.parse("2026-12-08T02:00:00Z");
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final UUID competition = UUID.randomUUID();
  private TableBoardService service;

  @BeforeEach
  void setUp() {
    service = new TableBoardService(jdbc);
    when(jdbc.queryForList(contains("from competitions"), eq(competition)))
        .thenReturn(List.of(Map.of("id", competition, "title", "冬季积分赛", "status", "RUNNING")));
  }

  @Test
  void normalizingTableNumberRemovesAllWhitespaceAndCase() {
    assertEquals("1号台", TableBoardService.normalize("1 号台"));
    assertEquals("1号台", TableBoardService.normalize(" 1号台 "));
    assertEquals("tablea", TableBoardService.normalize("Table A"));
    assertEquals("1号台", TableBoardService.normalize("1\t号\n台"));
  }

  @Test
  void groupsPendingAndLiveMatchesByTable() {
    stubRows(row("1 号台", "PLAYING", T0, 1, 1), row("1 号台", "READY", T0.plusSeconds(900), 1, 2),
        row("2 号台", "READY", T0.plusSeconds(900), 1, 3));

    var board = service.board(competition);

    assertEquals(1, board.get("playing_count"));
    assertEquals(2, board.get("ready_count"));
    assertEquals("RUNNING", board.get("competition_status"));
    var tables = tables(board);
    assertEquals(List.of("1 号台", "2 号台"), tables.stream().map(item -> item.get("table_number")).toList());
    assertEquals(1, matches(tables.get(0), "playing").size());
    assertEquals(1, matches(tables.get(0), "ready").size());
    assertEquals(0, matches(tables.get(1), "playing").size());
    assertEquals(1, matches(tables.get(1), "ready").size());
  }

  @Test
  void tableNumbersSortNumerically() {
    stubRows(row("10 号台", "READY", T0, 1, 1), row("2 号台", "READY", T0, 1, 2),
        row("1 号台", "READY", T0, 1, 3));

    var tables = tables(service.board(competition));

    assertEquals(List.of("1 号台", "2 号台", "10 号台"),
        tables.stream().map(item -> item.get("table_number")).toList());
  }

  @Test
  void sameTableIgnoringSpacingIsMerged() {
    stubRows(row("1 号台", "PLAYING", T0, 1, 1), row("1号台", "READY", T0.plusSeconds(600), 1, 2));

    var tables = tables(service.board(competition));

    assertEquals(1, tables.size());
    assertEquals("1 号台", tables.getFirst().get("table_number"));
    assertEquals(1, matches(tables.getFirst(), "playing").size());
    assertEquals(1, matches(tables.getFirst(), "ready").size());
  }

  @Test
  void liveMatchLeadsTheTableQueue() {
    stubRows(row("1 号台", "READY", T0, 1, 2), row("1 号台", "PLAYING", T0.plusSeconds(1800), 1, 1));

    var table = tables(service.board(competition)).getFirst();

    assertEquals(1, matches(table, "playing").size());
    assertEquals(1, matches(table, "ready").size());
    assertEquals(2, rowNumber(matches(table, "ready").getFirst()));
  }

  @Test
  void queuedMatchesSortByStartTimeWithUnsetLast() {
    stubRows(row("1 号台", "READY", null, 1, 3), row("1 号台", "READY", T0.plusSeconds(600), 1, 2),
        row("1 号台", "READY", T0, 1, 1));

    var ready = matches(tables(service.board(competition)).getFirst(), "ready");

    assertEquals(List.of(1, 2, 3), ready.stream().map(TableBoardServiceTest::rowNumber).toList());
  }

  @Test
  void matchesWithoutTableAreReportedSeparately() {
    stubRows(row(null, "READY", T0, 1, 1), row("   ", "READY", T0, 1, 2), row("1 号台", "PLAYING", T0, 2, 1));

    var board = service.board(competition);

    assertEquals(2, board.get("unscheduled_count"));
    assertEquals(2, ((List<?>) board.get("unscheduled")).size());
    assertEquals(1, tables(board).size());
    assertEquals(1, board.get("playing_count"));
    assertEquals(0, board.get("ready_count"));
  }

  @Test
  void onlyUndecidedAndUnplayedMatchesAreQueried() {
    stubRows();

    service.board(competition);

    verify(jdbc).queryForList(contains("m.status in ('READY','PLAYING')"), eq(competition));
    verify(jdbc).queryForList(contains("m.player_a_user_id is not null and m.player_b_user_id is not null"),
        eq(competition));
    verify(jdbc).queryForList(contains("c.status<>'DRAFT'"), eq(competition));
  }

  @Test
  void draftOrMissingCompetitionIsNotFound() {
    when(jdbc.queryForList(contains("from competitions"), eq(competition))).thenReturn(List.of());

    var error = assertThrows(BusinessException.class, () -> service.board(competition));

    assertEquals("COMPETITION_NOT_FOUND", error.code());
    verify(jdbc, never()).queryForList(contains("from matches m"), eq(competition));
  }

  @Test
  void boardNeverWrites() {
    stubRows(row("1 号台", "READY", T0, 1, 1));

    service.board(competition);

    verify(jdbc, never()).update(anyString(), any(Object[].class));
    verify(jdbc, never()).update(anyString());
  }

  @SafeVarargs
  private void stubRows(Map<String, Object>... rows) {
    when(jdbc.queryForList(contains("from matches m"), eq(competition))).thenReturn(List.of(rows));
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> tables(Map<String, Object> board) {
    return (List<Map<String, Object>>) board.get("tables");
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> matches(Map<String, Object> table, String key) {
    return (List<Map<String, Object>>) table.get(key);
  }

  private static int rowNumber(Map<String, Object> row) {
    return ((Number) row.get("match_number")).intValue();
  }

  private static Map<String, Object> row(String table, String status, Instant scheduledAt, int round, int match) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", UUID.randomUUID());
    row.put("table_number", table);
    row.put("status", status);
    row.put("scheduled_at", scheduledAt == null ? null : Timestamp.from(scheduledAt));
    row.put("round_number", round);
    row.put("match_number", match);
    return row;
  }
}
