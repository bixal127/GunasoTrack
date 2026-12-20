package com.gunasotrack.unit;

import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class UserTest {

    private static final int MAX = 5;
    private static final Duration LOCK = Duration.ofMinutes(15);
    private static final Instant NOW = Instant.parse("2026-12-20T05:00:00Z");

    private static User citizen() {
        return new User("Sita Sharma", "  Sita@Example.COM ", null, "hash", Role.CITIZEN, NOW);
    }

    @Test
    void emailIsStoredTrimmedAndInLowerCase() {
        assertThat(citizen().getEmail()).isEqualTo("sita@example.com");
    }

    @Test
    void fourWrongPasswordsDoNotLock() {
        User user = citizen();
        for (int i = 0; i < MAX - 1; i++) {
            assertThat(user.recordFailedLogin(MAX, LOCK, NOW)).isFalse();
        }
        assertThat(user.isLocked(NOW)).isFalse();
        assertThat(user.getFailedLogins()).isEqualTo(4);
    }

    @Test
    void fifthWrongPasswordLocksForFifteenMinutes() {
        User user = citizen();
        for (int i = 0; i < MAX - 1; i++) {
            user.recordFailedLogin(MAX, LOCK, NOW);
        }
        assertThat(user.recordFailedLogin(MAX, LOCK, NOW)).isTrue();

        assertThat(user.isLocked(NOW)).isTrue();
        assertThat(user.isLocked(NOW.plus(LOCK).minusSeconds(1))).isTrue();
        assertThat(user.isLocked(NOW.plus(LOCK))).isFalse();
    }

    @Test
    void afterTheLockRunsOutCountingStartsAgain() {
        User user = citizen();
        for (int i = 0; i < MAX; i++) {
            user.recordFailedLogin(MAX, LOCK, NOW);
        }
        Instant later = NOW.plus(LOCK).plusSeconds(1);

        assertThat(user.recordFailedLogin(MAX, LOCK, later)).isFalse();
        assertThat(user.getFailedLogins()).isEqualTo(1);
        assertThat(user.isLocked(later)).isFalse();
    }

    @Test
    void successfulSignInClearsTheCount() {
        User user = citizen();
        for (int i = 0; i < MAX; i++) {
            user.recordFailedLogin(MAX, LOCK, NOW);
        }
        user.clearFailedLogins();

        assertThat(user.getFailedLogins()).isZero();
        assertThat(user.isLocked(NOW)).isFalse();
    }
}
