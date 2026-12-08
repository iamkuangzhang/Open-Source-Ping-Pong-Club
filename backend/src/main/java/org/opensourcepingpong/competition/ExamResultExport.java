package org.opensourcepingpong.competition;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.opensourcepingpong.common.api.BusinessException;
import org.opensourcepingpong.organization.AuthorizationService;
import org.opensourcepingpong.organization.Permission;
import org.opensourcepingpong.organization.RoleCode;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExamResultExport {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private final GroupStandingsService standings;

    ExamResultExport(JdbcTemplate jdbc, AuthorizationService auth, GroupStandingsService standings) {
        this.jdbc = jdbc;
        this.auth = auth;
        this.standings = standings;
    }

    @Transactional
    public byte[] file(UUID operator, UUID competition) {
        auth.require(operator, Permission.COMPETITION_MANAGE);
        var rows = jdbc.queryForList("select status,format,competition_type,creator_user_id from competitions where id=?", competition);
        if (rows.isEmpty()) throw new BusinessException(HttpStatus.NOT_FOUND, "COMPETITION_NOT_FOUND", "赛事不存在");
        var contest = rows.getFirst();
        if (!operator.equals(contest.get("creator_user_id")) && !auth.roles(operator).contains(RoleCode.ADVISOR)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PERMISSION_DENIED", "仅本赛事创建者或指导老师可导出成绩");
        }
        if (!"EXAM".equals(contest.get("competition_type")) || !"FINISHED".equals(contest.get("status"))) {
            throw new BusinessException(HttpStatus.CONFLICT, "EXAM_EXPORT_UNAVAILABLE", "仅已完成的考试赛支持成绩导出");
        }
        Map<UUID, Player> players = new LinkedHashMap<>();
        jdbc.query("""
            select e.user_id,coalesce(e.exam_real_name,a.real_name,p.real_name,p.nickname,'未填写') name,
              coalesce(e.exam_student_number,a.student_number,p.student_number,'') student_number
            from competition_entries e left join user_profiles p on p.user_id=e.user_id
            left join lateral (select real_name,student_number from membership_applications
                where user_id=e.user_id and status='APPROVED' order by reviewed_at desc nulls last,id limit 1) a on true
            where e.competition_id=? and e.status='APPROVED' order by e.registered_at,e.id
            """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                players.put(rs.getObject(1, UUID.class), new Player(rs.getString(2), rs.getString(3)));
            }, competition);
        var matches = jdbc.query("""
            select m.round_number,m.match_number,m.player_a_user_id,m.player_b_user_id,m.winner_user_id,
                m.loser_user_id,m.result_type,m.player_a_games,m.player_b_games,s.name
            from matches m join competition_stages s on s.id=m.stage_id
            where m.competition_id=? and m.status='COMPLETED'
            order by s.stage_order,m.round_number,m.match_number,m.id
            """, (rs,i) -> new Match(rs.getInt(1),rs.getInt(2),rs.getObject(3,UUID.class),rs.getObject(4,UUID.class),
                rs.getObject(5,UUID.class),rs.getObject(6,UUID.class),rs.getString(7),rs.getInt(8),rs.getInt(9),rs.getString(10)), competition);
        Map<UUID, Placement> placements = new HashMap<>();
        if ("ROUND_ROBIN".equals(contest.get("format"))) {
            for (var group : standings.list(competition)) for (var row : group.rows()) {
                placements.put(row.userId(), new Placement(group.name(), "TIE_UNRESOLVED".equals(row.tieStatus())
                    ? "并列第 " + row.rank() + " 名（未裁定）" : Integer.toString(row.rank())));
            }
        } else {
            int finalRound = matches.stream().mapToInt(Match::round).max().orElse(0);
            for (var match : matches) {
                if (match.loser() != null) placements.put(match.loser(), new Placement("单淘汰",
                    Long.toString((1L << Math.min(30, finalRound-match.round()))+1)));
                if (match.round() == finalRound && match.winner() != null) placements.put(match.winner(), new Placement("单淘汰", "1"));
            }
        }
        List<List<String>> results = new ArrayList<>();
        results.add(List.of("姓名","学号","组别","排名","场次","胜场","负场"));
        for (var entry : players.entrySet()) {
            UUID user = entry.getKey();
            var place = placements.getOrDefault(user,new Placement("",""));
            long wins = matches.stream().filter(m -> user.equals(m.winner()) && m.loser() != null).count();
            long losses = matches.stream().filter(m -> user.equals(m.loser())).count();
            results.add(List.of(entry.getValue().name(),entry.getValue().studentNumber(),place.group(),place.rank(),
                Long.toString(wins+losses),Long.toString(wins),Long.toString(losses)));
        }
        List<List<String>> games = new ArrayList<>();
        games.add(List.of("阶段","轮次","场次","选手甲","选手乙","胜方","局分","结果"));
        for (var match : matches) {
            games.add(List.of(match.stage(),Integer.toString(match.round()),Integer.toString(match.number()),
                name(players,match.a()),name(players,match.b()),name(players,match.winner()),
                match.gamesA()+" : "+match.gamesB(),switch (Objects.toString(match.type(),"")) {
                    case "NORMAL" -> "正常完赛"; case "BYE" -> "轮空"; case "WALKOVER" -> "弃权";
                    case "RETIREMENT" -> "退赛"; default -> "未分类";
                }));
        }
        byte[] workbook = workbook(results,games);
        jdbc.update("""
            insert into audit_logs(id,operator_user_id,action,target_type,target_id)
            values (?,?,'EXAM_RESULTS_EXPORTED','COMPETITION',?)
            """,UUID.randomUUID(),operator,competition);
        return workbook;
    }

    private static String name(Map<UUID,Player> players,UUID id) {
        return id == null ? "" : players.getOrDefault(id,new Player("未填写","")).name();
    }

    // String cells preserve leading zeroes and never interpret user input as a formula.
    private static byte[] workbook(List<List<String>> results,List<List<String>> games) {
        try (var bytes = new ByteArrayOutputStream(); var zip = new ZipOutputStream(bytes,StandardCharsets.UTF_8)) {
            write(zip,"[Content_Types].xml","""
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                </Types>
                """);
            write(zip,"_rels/.rels","""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>
                """);
            write(zip,"xl/workbook.xml","""
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets><sheet name="选手成绩" sheetId="1" r:id="rId1"/><sheet name="场次结果" sheetId="2" r:id="rId2"/></sheets>
                </workbook>
                """);
            write(zip,"xl/_rels/workbook.xml.rels","""
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                </Relationships>
                """);
            write(zip,"xl/worksheets/sheet1.xml",sheet(results));
            write(zip,"xl/worksheets/sheet2.xml",sheet(games));
            zip.finish();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
    private static void write(ZipOutputStream zip,String name,String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
    private static String sheet(List<List<String>> rows) {
        var data = new StringBuilder("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for (var row : rows) {
            data.append("<row>");
            for (String value : row) data.append("<c t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                .append(xml(value)).append("</t></is></c>");
            data.append("</row>");
        }
        return data.append("</sheetData></worksheet>").toString();
    }
    private static String xml(String text) {
        var clean = new StringBuilder();
        text.codePoints().filter(cp -> cp==9 || cp==10 || cp==13 || (cp>=32 && cp<=0xd7ff)
            || (cp>=0xe000 && cp<=0xfffd) || cp>=0x10000).forEach(clean::appendCodePoint);
        return clean.toString().replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
    }

    private record Player(String name,String studentNumber) {}
    private record Placement(String group,String rank) {}
    private record Match(int round,int number,UUID a,UUID b,UUID winner,UUID loser,String type,int gamesA,int gamesB,String stage) {}
}
