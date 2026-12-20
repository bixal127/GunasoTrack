package com.gunasotrack.security;

import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Loads users for form login. The username is the email address. */
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final UserRepository users;
    private final Clock clock;

    public AppUserDetailsService(UserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) {
        return users.findByEmail(User.normaliseEmail(email))
                .map(user -> new AppUserDetails(user, clock.instant()))
                .orElseThrow(() -> new UsernameNotFoundException("No user with this email"));
    }
}
