package org.opensourcepingpong.competition;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CompetitionStartService {
    private final JdbcTemplate jdbc;

    CompetitionStartService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Scheduled(initialDelayString = "${app.competitions.start-scan-ms:1000}",
        fixedDelayString = "${app.competitions.start-scan-ms:1000}")
    @Transactional
    public int startDueCompetitions() {
        // READY is set only after confirming the draw. Keep a playable match check
        // as a safeguard, and share the same row lock as manual start and cancellation.
        return jdbc.update("""
            with due as (
                select c.id from competitions c
                where c.status='READY' and c.start_time<=now()
                  and exists (select 1 from matches m where m.competition_id=c.id and m.status='READY'
                    and m.player_a_user_id is not null and m.player_b_user_id is not null)
                order by c.start_time,c.id limit 100 for update of c skip locked
            )
            update competitions c set status='RUNNING',version=c.version+1,updated_at=now()
            from due where c.id=due.id and c.status='READY'
            """);
    }
}
