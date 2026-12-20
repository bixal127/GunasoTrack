package com.gunasotrack.user;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.user.api.MeResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

@Service
public class UserService {

    static final String EMAIL_TAKEN = "An account with this email already exists. Sign in instead, or use another email.";

    private final UserRepository users;
    private final StaffAssignmentRepository assignments;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public UserService(UserRepository users, StaffAssignmentRepository assignments,
                       PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.assignments = assignments;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /** Self-registration always creates a CITIZEN. Staff accounts are created by an administrator. */
    @Transactional
    public User registerCitizen(RegistrationForm form) {
        String email = User.normaliseEmail(form.getEmail());
        if (users.existsByEmail(email)) {
            throw new BusinessException(EMAIL_TAKEN);
        }
        String phone = form.getPhone() == null || form.getPhone().isBlank() ? null : form.getPhone().trim();
        User user = new User(form.getFullName().trim(), email, phone,
                passwordEncoder.encode(form.getPassword()), Role.CITIZEN, clock.instant());
        try {
            return users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Two registrations with the same email at the same moment: the unique constraint stops the second.
            throw new BusinessException(EMAIL_TAKEN);
        }
    }

    @Transactional(readOnly = true)
    public MeResponse me(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> new NotFoundException("User not found."));
        List<MeResponse.Assignment> scope = assignments.findActiveForUser(userId).stream()
                .map(UserService::toAssignment)
                .toList();
        return new MeResponse(user.getId(), user.getFullName(), user.getEmail(), user.getRole(),
                user.getRole().getLabel(), scope);
    }

    private static MeResponse.Assignment toAssignment(StaffAssignment a) {
        Ward ward = a.getWard();
        return new MeResponse.Assignment(a.getRole(), a.getDepartment().getId(), a.getDepartment().getName(),
                ward == null ? null : ward.getId(),
                ward == null ? null : ward.getWardNo(),
                ward == null ? null : ward.getName());
    }
}
