package com.gunasotrack.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;

/**
 * Signs a user out everywhere by deleting their sessions from the SPRING_SESSION table. Used when an administrator
 * deactivates an account or changes its role, so the old permissions stop working at once instead of at the
 * next sign-in.
 */
@Component
public class SessionTerminator {

    private static final Logger log = LoggerFactory.getLogger(SessionTerminator.class);

    private final FindByIndexNameSessionRepository<? extends Session> sessions;

    public SessionTerminator(FindByIndexNameSessionRepository<? extends Session> sessions) {
        this.sessions = sessions;
    }

    /** @param email the user's sign-in name (Spring Session indexes sessions by it) */
    public void signOutEverywhere(Long userId, String email) {
        var found = sessions.findByPrincipalName(email).keySet();
        found.forEach(sessions::deleteById);
        if (!found.isEmpty()) {
            log.info("Ended {} session(s) of user {}", found.size(), userId);
        }
    }
}
