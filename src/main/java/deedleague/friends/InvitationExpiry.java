package deedleague.friends;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Notices deed invitations that have expired unanswered, ends them, and tells the deeds component,
 * every {@code deedleague.invitations.expiry-check} (30 seconds unless set), so within a minute.
 */
// @spec FRND-DINV-006, DEED-INV-005
@Configuration
@EnableScheduling
public class InvitationExpiry {

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    public InvitationExpiry(JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    @Scheduled(fixedDelayString = "${deedleague.invitations.expiry-check:PT30S}")
    @Transactional
    public void endExpired() {
        List<Long> deeds = jdbc.queryForList("""
                UPDATE invitations SET ended_at = now()
                WHERE kind = 'deed' AND ended_at IS NULL AND used_at IS NULL AND expires_at <= now()
                RETURNING deed_id
                """, Long.class);
        deeds.forEach(id -> events.publishEvent(new DeedInvitationExpired(id)));
    }
}
