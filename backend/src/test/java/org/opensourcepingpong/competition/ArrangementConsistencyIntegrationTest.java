package org.opensourcepingpong.competition;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.opensourcepingpong.organization.AuthorizationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/** Verifies that the management preview and the persisted arrangement describe the same matches. */
@SpringBootTest
@org.springframework.context.annotation.Import(org.opensourcepingpong.organization.LegacyContractTestPolicy.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ArrangementConsistencyIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ScheduleService schedules;
    @MockitoBean AuthorizationService authorization;

    @Test
    void eliminationPreviewMatchesPersistedSchedule() {
        assertPreviewMatchesSchedule("SINGLE_ELIMINATION", 8);
    }

    @Test
    void eliminationPreviewWithByesMatchesPersistedSchedule() {
        assertPreviewMatchesSchedule("SINGLE_ELIMINATION", 13);
    }

    @Test
    void roundRobinPreviewMatchesPersistedSchedule() {
        assertPreviewMatchesSchedule("ROUND_ROBIN", 4);
    }

    private void assertPreviewMatchesSchedule(String format, int playerCount) {
        Fixture fixture = fixture(format, playerCount);
        var preview = schedules.preview(fixture.manager(), fixture.competition(), 42L);

        schedules.arrange(fixture.manager(), fixture.competition(), 42L);

        @SuppressWarnings("unchecked")
        var expected = (List<Map<String, Object>>) preview.get("matches");
        var actual = jdbc.queryForList("""
            select round_number,match_number,player_a_user_id,player_b_user_id
            from matches where competition_id=? order by round_number,match_number
            """, fixture.competition());
        assertEquals(expected.size(), actual.size());
        for (int index = 0; index < expected.size(); index++) {
            Map<String, Object> previewMatch = expected.get(index);
            Map<String, Object> persisted = actual.get(index);
            assertEquals(((Number) previewMatch.get("round")).intValue(),
                ((Number) persisted.get("round_number")).intValue(), "round at index " + index);
            assertEquals(((Number) previewMatch.get("match")).intValue(),
                ((Number) persisted.get("match_number")).intValue(), "match number at index " + index);
            assertEquals(previewMatch.get("playerA"), persisted.get("player_a_user_id"), "player A at index " + index);
            assertEquals(previewMatch.get("playerB"), persisted.get("player_b_user_id"), "player B at index " + index);
        }
    }

    private Fixture fixture(String format, int count) {
        UUID manager = UUID.randomUUID();
        List<UUID> players = new ArrayList<>();
        for (int index = 0; index < count; index++) players.add(UUID.randomUUID());
        for (UUID user : players) insertUser(user);
        insertUser(manager);
        UUID competition = UUID.randomUUID();
        jdbc.update("""
            insert into competitions(id,title,competition_type,event_type,format,status,registration_scope,
                registration_requires_review,max_participants,best_of,location,creator_user_id)
            values(?,'US-24 编排一致性测试','DAILY','SINGLES',?,'ARRANGING','PUBLIC',false,64,3,'测试场地',?)
            """, competition, format, manager);
        for (UUID user : players) {
            jdbc.update("""
                insert into competition_entries(id,competition_id,user_id,status,registered_at)
                values(?,?,?,'APPROVED',?)
                """, UUID.randomUUID(), competition, user, Timestamp.from(Instant.now()));
        }
        return new Fixture(manager, competition);
    }

    private void insertUser(UUID id) {
        jdbc.update("insert into users(id,account,password_hash,status) values(?,?,'test-only-hash','NORMAL')",
            id, "us24_" + id.toString().substring(0, 26));
    }

    private record Fixture(UUID manager, UUID competition) {}
}
