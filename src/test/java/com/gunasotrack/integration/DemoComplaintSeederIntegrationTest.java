package com.gunasotrack.integration;

import com.gunasotrack.config.DemoClock;
import com.gunasotrack.config.DemoComplaintSeeder;
import com.gunasotrack.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The sample complaints go through the real services at past moments, so they must look exactly like real ones:
 * every state, escalations from the past, ticket numbers in filing order, and the clock back at the present.
 */
@TestPropertySource(properties = {"app.seed-demo-data=true", "app.seed-demo-complaints=true"})
class DemoComplaintSeederIntegrationTest extends IntegrationTest {

    @Autowired
    private DemoComplaintSeeder seeder;
    @Autowired
    private Clock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void sampleComplaintsCoverEveryStateWithAPlausibleHistory() {
        long before = jdbc.queryForObject("select coalesce(max(id), 0) from complaints", Long.class);

        int filed = seeder.seed();

        String mine = " from complaints where id > " + before;
        assertThat(jdbc.queryForObject("select count(*)" + mine, Integer.class)).isEqualTo(filed).isEqualTo(19);
        assertThat(jdbc.queryForList("select distinct status" + mine, String.class)).contains(
                "NEW", "ASSIGNED", "IN_PROGRESS", "ON_HOLD", "RESOLVED", "CLOSED", "REJECTED");
        // The duplicate was merged, then closed together with its main complaint.
        assertThat(jdbc.queryForObject("select count(*)" + mine + " and parent_id is not null and status = 'CLOSED'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("select distinct sla_status" + mine, String.class)).contains("MET", "MISSED");

        // Escalated by the deadline checks played between the steps, up to level 3, on past days.
        List<Integer> levels = jdbc.queryForList("select level from escalations where complaint_id > " + before,
                Integer.class);
        assertThat(levels).contains(1, 2, 3);
        LocalDateTime firstEscalation = utcTime(jdbc.queryForObject(
                "select min(created_at) from escalations where complaint_id > " + before, Object.class));
        assertThat(firstEscalation).isBefore(nowUtc().minusDays(30));

        // Ticket numbers follow the filing dates, everything happened in the past, and history follows its complaint.
        List<LocalDateTime> filedAt = jdbc.queryForList("select created_at" + mine + " order by id", Object.class)
                .stream().map(IntegrationTest::utcTime).toList();
        assertThat(filedAt).isSorted().allMatch(t -> t.isBefore(nowUtc()));
        assertThat(filedAt.getFirst()).isBefore(nowUtc().minusDays(140));
        assertThat(jdbc.queryForObject("""
                select count(*) from complaint_history h join complaints c on c.id = h.complaint_id
                 where c.id > ? and h.created_at < c.created_at""", Integer.class, before)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from feedback where complaint_id > " + before, Integer.class))
                .isGreaterThanOrEqualTo(7);

        // The clock is back at the real present for everyone else.
        assertThat(clock).isInstanceOf(DemoClock.class);
        assertThat(clock.instant()).isCloseTo(Instant.now(), within(Duration.ofSeconds(5)));
    }

    /** Times are stored in UTC (hibernate.jdbc.time_zone) and read back as plain date-times. */
    private static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
