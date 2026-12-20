package com.gunasotrack.security;

import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

/**
 * Locks an account for a while after too many wrong passwords in a row (app.security.*).
 * Spring Security publishes an event for every sign-in attempt; this class listens to them.
 * While an account is locked, sign-in fails with a "locked" error before the password is checked,
 * so attempts during the lock do not extend it.
 */
@Service
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);

    private final UserRepository users;
    private final Clock clock;
    private final int maxAttempts;
    private final Duration lockFor;

    public LoginAttemptService(UserRepository users, Clock clock,
                               @Value("${app.security.max-failed-logins}") int maxAttempts,
                               @Value("${app.security.lock-duration}") Duration lockFor) {
        this.users = users;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.lockFor = lockFor;
    }

    @EventListener
    @Transactional
    public void onBadPassword(AuthenticationFailureBadCredentialsEvent event) {
        // Unknown emails produce the same event: there is nothing to count for them.
        users.findByEmail(User.normaliseEmail(event.getAuthentication().getName())).ifPresent(user -> {
            if (user.recordFailedLogin(maxAttempts, lockFor, clock.instant())) {
                log.warn("Account {} locked for {} after {} wrong passwords", user.getId(), lockFor, maxAttempts);
            }
        });
    }

    @EventListener
    @Transactional
    public void onSuccess(AuthenticationSuccessEvent event) {
        if (event.getAuthentication().getPrincipal() instanceof AppUserDetails principal) {
            users.findById(principal.getId())
                    .filter(user -> user.getFailedLogins() > 0 || user.getLockedUntil() != null)
                    .ifPresent(User::clearFailedLogins);
        }
    }
}
