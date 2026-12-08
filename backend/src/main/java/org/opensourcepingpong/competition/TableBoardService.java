package org.opensourcepingpong.competition;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 只读球台看板：把赛事里「待打」和「进行中」的场次按球台聚合，供裁判现场调度。
 *
 * <p>只查询、不写入，也不改动场次状态。未安排球台或球台为空的场次单独归入 `unscheduled`，
 * 双方尚未确定的场次（等待晋级选手）不进入看板，避免裁判看到无法开打的场次。
 */
@Service
public class TableBoardService {
  private final JdbcTemplate jdbc;

  public TableBoardService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public Map<String, Object> board(UUID competitionId) {
    var competitions = jdbc.queryForList("""
        select id,title,status from competitions
        where id=? and status<>'DRAFT' and not cancelled_from_draft
        """, competitionId);
    if (competitions.isEmpty()) {
      throw new BusinessException(HttpStatus.NOT_FOUND, "COMPETITION_NOT_FOUND", "赛事不存在");
    }
    var competition = competitions.getFirst();
    var rows = jdbc.queryForList("""
        select m.id,m.round_number,m.match_number,m.group_id,m.status,m.table_number,m.scheduled_at,m.started_at,
               m.best_of,m.version,m.player_a_user_id,m.player_b_user_id,m.player_a_games,m.player_b_games,
               a.nickname player_a_name,b.nickname player_b_name,g.name group_name
        from matches m
        join competitions c on c.id=m.competition_id
        left join user_profiles a on a.user_id=m.player_a_user_id
        left join user_profiles b on b.user_id=m.player_b_user_id
        left join competition_groups g on g.id=m.group_id
        where m.competition_id=? and c.status<>'DRAFT' and not c.cancelled_from_draft
          and m.status in ('READY','PLAYING')
          and m.player_a_user_id is not null and m.player_b_user_id is not null
        order by m.round_number,m.match_number
        """, competitionId);

    var ordered = new ArrayList<>(rows);
    ordered.sort(MATCH_ORDER);
    var tables = new LinkedHashMap<String, Bucket>();
    var unscheduled = new ArrayList<Map<String, Object>>();
    for (var row : ordered) {
      String table = text(row.get("table_number"));
      if (table.isEmpty()) {
        unscheduled.add(row);
        continue;
      }
      var bucket = tables.computeIfAbsent(normalize(table),
          key -> new Bucket(table, new ArrayList<>(), new ArrayList<>()));
      if ("PLAYING".equals(row.get("status"))) bucket.playing().add(row);
      else bucket.ready().add(row);
    }

    var buckets = new ArrayList<>(tables.values());
    buckets.sort(Comparator.comparing(Bucket::table, TableBoardService::compareTables));
    var tableViews = new ArrayList<Map<String, Object>>();
    int playing = 0, ready = 0;
    for (var bucket : buckets) {
      var view = new LinkedHashMap<String, Object>();
      view.put("table_number", bucket.table());
      view.put("playing", bucket.playing());
      view.put("ready", bucket.ready());
      tableViews.add(view);
      playing += bucket.playing().size();
      ready += bucket.ready().size();
    }

    var result = new LinkedHashMap<String, Object>();
    result.put("competition_id", competition.get("id"));
    result.put("title", competition.get("title"));
    result.put("competition_status", competition.get("status"));
    result.put("playing_count", playing);
    result.put("ready_count", ready);
    result.put("unscheduled_count", unscheduled.size());
    result.put("tables", tableViews);
    result.put("unscheduled", unscheduled);
    return result;
  }

  /** 进行中的场次排在前面，其余按开打时间（未填时间的排最后），最后用轮次与场序兜底。 */
  private static final Comparator<Map<String, Object>> MATCH_ORDER = Comparator
      .comparingInt((Map<String, Object> row) -> "PLAYING".equals(row.get("status")) ? 0 : 1)
      .thenComparing(TableBoardService::scheduledAt, Comparator.nullsLast(Comparator.naturalOrder()))
      .thenComparingInt(row -> number(row.get("round_number")))
      .thenComparingInt(row -> number(row.get("match_number")));

  /** 「2 号台」排在「10 号台」之前：先比数字前缀，再退回不区分大小写的字典序。 */
  private static int compareTables(String left, String right) {
    Integer a = leadingNumber(left), b = leadingNumber(right);
    if (a != null && b != null && !a.equals(b)) return Integer.compare(a, b);
    if (a != null && b == null) return -1;
    if (a == null && b != null) return 1;
    int compared = String.CASE_INSENSITIVE_ORDER.compare(left, right);
    return compared != 0 ? compared : left.compareTo(right);
  }

  private static Integer leadingNumber(String value) {
    int end = 0;
    while (end < value.length() && Character.isDigit(value.charAt(end))) end++;
    if (end == 0) return null;
    try {
      return Integer.valueOf(value.substring(0, end));
    } catch (NumberFormatException overflow) {
      return null;
    }
  }

  private static Instant scheduledAt(Map<String, Object> row) {
    Object value = row.get("scheduled_at");
    if (value instanceof Timestamp at) return at.toInstant();
    if (value instanceof Instant at) return at;
    return null;
  }

  private static int number(Object value) {
    return value instanceof Number number ? number.intValue() : 0;
  }

  private static String text(Object value) {
    return value == null ? "" : value.toString().strip();
  }

  /** 「1号台」「1 号台」视为同一球台，与改期时 `lower(table_number)` 的占用口径保持一致。 */
  private static String normalize(String table) {
    return table.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
  }

  private record Bucket(String table, List<Map<String, Object>> playing, List<Map<String, Object>> ready) {}
}
