package org.opensourcepingpong.competition;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
@ConditionalOnProperty(name="app.competitions.auto-close", matchIfMissing=true)
class RegistrationDeadlineService {
    private final JdbcTemplate jdbc;
    RegistrationDeadlineService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @Scheduled(initialDelayString="${app.competitions.deadline-scan-ms:60000}", fixedDelayString="${app.competitions.deadline-scan-ms:60000}")
    @Transactional
    public int closeDueRegistrations() {
        // Entries, reviews and capacity edits lock the same competition row.
        var due = jdbc.queryForList("""
            select c.id from competitions c where c.status='REGISTRATION' and c.registration_end<=now()
              and (select count(*) from competition_entries e where e.competition_id=c.id and e.status='APPROVED') >= 2
              and not exists(select 1 from competition_entries e where e.competition_id=c.id and e.status='PENDING')
            order by c.registration_end,c.id limit 100 for update of c skip locked
            """, UUID.class);
        int updated=0;
        for (UUID id : due) updated+=jdbc.update("""
            update competitions c set status='ARRANGING',version=version+1,updated_at=now()
            where c.id=? and c.status='REGISTRATION' and c.registration_end<=now()
              and (select count(*) from competition_entries e where e.competition_id=c.id and e.status='APPROVED') >= 2
              and not exists(select 1 from competition_entries e where e.competition_id=c.id and e.status='PENDING')
            """,id);
        return updated;
    }
}
