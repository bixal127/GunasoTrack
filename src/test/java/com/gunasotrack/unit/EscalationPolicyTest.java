package com.gunasotrack.unit;

import com.gunasotrack.complaint.escalation.EscalationPolicy;
import com.gunasotrack.sla.SlaClock.Deadline;
import com.gunasotrack.sla.SlaClock.Reading;
import com.gunasotrack.sla.SlaStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static java.time.Duration.ofHours;
import static java.time.Duration.ofMinutes;
import static org.assertj.core.api.Assertions.assertThat;

/** Which escalation level a reading calls for (brief §7, design D7). The fix time is 14 hours throughout. */
class EscalationPolicyTest {

    private static final Duration FIX = ofHours(14);

    private static Reading reading(SlaStatus status, Deadline deadline, Duration left) {
        return new Reading(status, deadline, Instant.EPOCH, 0, left, false);
    }

    private static int level(SlaStatus status, Deadline deadline, Duration left) {
        return EscalationPolicy.levelFor(reading(status, deadline, left), FIX, 2.0);
    }

    @Test
    void onTrackIsNotEscalated() {
        assertThat(level(SlaStatus.ON_TRACK, Deadline.RESOLUTION, ofHours(10))).isZero();
    }

    @Test
    void atRiskIsLevelOneOnEitherDeadline() {
        assertThat(level(SlaStatus.AT_RISK, Deadline.FIRST_RESPONSE, ofMinutes(30))).isEqualTo(1);
        assertThat(level(SlaStatus.AT_RISK, Deadline.RESOLUTION, ofHours(2))).isEqualTo(1);
    }

    @Test
    void overdueIsLevelTwo() {
        assertThat(level(SlaStatus.BREACHED, Deadline.RESOLUTION, Duration.ZERO)).isEqualTo(2);
        assertThat(level(SlaStatus.BREACHED, Deadline.RESOLUTION, ofHours(-27).minusMinutes(59))).isEqualTo(2);
    }

    @Test
    void overdueByTwiceTheFixTimeIsCritical() {
        assertThat(level(SlaStatus.BREACHED, Deadline.RESOLUTION, ofHours(-28))).isEqualTo(3);
        assertThat(level(SlaStatus.BREACHED, Deadline.RESOLUTION, ofHours(-100))).isEqualTo(3);
    }

    @Test
    void aLateFirstResponseIsNeverCritical() {
        // Level 3 is about the fix only (D7); a first response 100 hours late is "overdue".
        assertThat(level(SlaStatus.BREACHED, Deadline.FIRST_RESPONSE, ofHours(-100))).isEqualTo(2);
    }

    @Test
    void theMultiplierCanBeChanged() {
        Reading late = reading(SlaStatus.BREACHED, Deadline.RESOLUTION, ofHours(-14));
        assertThat(EscalationPolicy.levelFor(late, FIX, 1.0)).isEqualTo(3);
        assertThat(EscalationPolicy.levelFor(late, FIX, 1.5)).isEqualTo(2);
    }
}
