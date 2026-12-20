package com.gunasotrack.user;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.common.tx.AfterCommit;
import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.organisation.StaffAssignmentService;
import com.gunasotrack.security.SessionTerminator;
import com.gunasotrack.user.api.UserAdminDtos.UserCreateRequest;
import com.gunasotrack.user.api.UserAdminDtos.UserResponse;
import com.gunasotrack.user.api.UserAdminDtos.UserUpdateRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

/**
 * Accounts managed by the administrator: staff, other administrators and auditors. Citizens register themselves.
 *
 * <p>An administrator can never change their own role or deactivate their own account. Besides preventing
 * accidents, this guarantees there is always at least one active administrator.
 */
@Service
@Transactional
public class UserAdminService {

    private static final Logger log = LoggerFactory.getLogger(UserAdminService.class);
    static final int MAX_PAGE_SIZE = 100;

    private final UserRepository users;
    private final StaffAssignmentService assignments;
    private final SessionTerminator sessionTerminator;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public UserAdminService(UserRepository users, StaffAssignmentService assignments,
                            SessionTerminator sessionTerminator, PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.assignments = assignments;
        this.sessionTerminator = sessionTerminator;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /** Users sorted by name, optionally filtered by role and by text in the name or email. */
    @Transactional(readOnly = true)
    public PageResponse<UserResponse> search(Role role, String query, int page, int size) {
        String pattern = query == null || query.isBlank() ? null : "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE),
                Sort.by("fullName").and(Sort.by("id")));
        Instant now = clock.instant();
        return PageResponse.of(users.search(role, pattern, pageable), u -> UserResponse.from(u, now));
    }

    @Transactional(readOnly = true)
    public UserResponse get(Long id) {
        return UserResponse.from(user(id), clock.instant());
    }

    public UserResponse create(UserCreateRequest request) {
        if (request.role() == Role.CITIZEN) {
            throw new BusinessException("Citizens create their own accounts on the registration page.");
        }
        String email = User.normaliseEmail(request.email());
        if (users.existsByEmail(email)) {
            throw new ConflictException("An account with this email already exists.");
        }
        User user = new User(request.fullName().trim(), email, blankToNull(request.phone()),
                passwordEncoder.encode(request.password()), request.role(), clock.instant());
        users.saveAndFlush(user);
        log.info("Admin created user {} with role {}", user.getId(), user.getRole());
        return UserResponse.from(user, clock.instant());
    }

    public UserResponse update(Long id, UserUpdateRequest request, Long adminId) {
        User user = user(id);
        boolean roleChanges = user.getRole() != request.role();
        boolean deactivates = user.isActive() && !request.active();

        if (id.equals(adminId) && (roleChanges || !request.active())) {
            throw new BusinessException("You can't change your own role or deactivate your own account. "
                    + "Ask another administrator.");
        }
        if (roleChanges && request.role() == Role.CITIZEN) {
            throw new BusinessException("A staff account can't be turned into a citizen account.");
        }
        if (roleChanges && user.getRole() == Role.CITIZEN) {
            throw new BusinessException("A citizen account can't be given a staff role. Create a separate staff account.");
        }

        user.updateProfile(request.fullName().trim(), blankToNull(request.phone()));
        user.setActive(request.active());
        if (roleChanges) {
            int ended = assignments.deactivateAllFor(user.getId());
            log.info("Role of user {} changed from {} to {}; {} assignment(s) switched off",
                    user.getId(), user.getRole(), request.role(), ended);
            user.changeRole(request.role());
        }
        if (roleChanges || deactivates) {
            // Their current sessions still carry the old role (or a deactivated account): end them, but only once
            // this change is safely committed.
            Long userId = user.getId();
            String email = user.getEmail();
            AfterCommit.run(() -> sessionTerminator.signOutEverywhere(userId, email));
        }
        return UserResponse.from(user, clock.instant());
    }

    private User user(Long id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException("User not found."));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
