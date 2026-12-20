package com.gunasotrack.security;

import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * The signed-in user as kept in the security context. It is serialised into the SPRING_SESSION tables, so it holds
 * only simple values, never JPA entities.
 */
public class AppUserDetails implements UserDetails, CredentialsContainer {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Long id;
    private final String email;
    private final String fullName;
    private final Role role;
    private final boolean active;
    private final boolean locked;
    private String passwordHash;

    public AppUserDetails(User user, Instant now) {
        this.id = user.getId();
        this.email = user.getEmail();
        this.fullName = user.getFullName();
        this.role = user.getRole();
        this.active = user.isActive();
        this.locked = user.isLocked(now);
        this.passwordHash = user.getPasswordHash();
    }

    public Long getId() { return id; }
    public String getFullName() { return fullName; }
    public Role getRole() { return role; }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(role.authority()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }

    @Override
    public boolean isAccountNonLocked() {
        return !locked;
    }

    /** Spring Security calls this after sign-in so the hash is not kept in the session. */
    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }
}
