package com.gunasotrack.complaint.access;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.workflow.Actor;
import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.Role;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Record-level security for one complaint (brief §4.1). Every service that reads or changes a complaint asks here.
 * <ul>
 *   <li>{@link #actorsFor}: how the user relates to the complaint (owner, assigned staff, its ward officer, its
 *       department head). The state machine decides from this which actions they may take.</li>
 *   <li>{@link #canView}: anyone with such a relation, plus admins and the auditor, who see everything read-only.
 *       Someone who may not see a complaint is told it was "not found" (design D1), so its existence isn't
 *       revealed.</li>
 * </ul>
 */
@Component
public class ComplaintAccessPolicy {

    private final StaffAssignmentRepository assignments;

    public ComplaintAccessPolicy(StaffAssignmentRepository assignments) {
        this.assignments = assignments;
    }

    public Set<Actor> actorsFor(AppUserDetails user, Complaint complaint) {
        Set<Actor> actors = EnumSet.noneOf(Actor.class);
        if (user == null) {
            return actors;
        }
        Long userId = user.getId();
        switch (user.getRole()) {
            // Citizens: their own complaints (complaints they follow are added in Phase 8, read-only).
            case CITIZEN -> {
                if (Objects.equals(complaint.getReporter().getId(), userId)) {
                    actors.add(Actor.OWNER);
                }
            }
            // Field staff: only what is assigned to them.
            case FIELD_STAFF -> {
                if (complaint.getAssignedStaff() != null && Objects.equals(complaint.getAssignedStaff().getId(), userId)) {
                    actors.add(Actor.ASSIGNED_STAFF);
                }
            }
            // Ward officers: their own wards, for the departments they cover.
            case WARD_OFFICER -> {
                if (assignments.existsByUserIdAndWardIdAndDepartmentIdAndRoleAndActiveTrue(userId,
                        complaint.getWard().getId(), complaint.getDepartment().getId(), AssignmentRole.OFFICER)) {
                    actors.add(Actor.WARD_OFFICER);
                }
            }
            // Department heads: their department in every ward.
            case DEPARTMENT_HEAD -> {
                if (assignments.existsByUserIdAndDepartmentIdAndRoleAndActiveTrue(userId,
                        complaint.getDepartment().getId(), AssignmentRole.HEAD)) {
                    actors.add(Actor.DEPARTMENT_HEAD);
                }
            }
            // The municipality's IT admin and the Mayor's Office read everything but take no part in cases.
            case ADMIN, AUDITOR -> {
            }
        }
        return actors;
    }

    public boolean canView(AppUserDetails user, Complaint complaint) {
        if (user == null) {
            return false;
        }
        return user.getRole() == Role.ADMIN || user.getRole() == Role.AUDITOR
                || !actorsFor(user, complaint).isEmpty();
    }

    /** Municipal staff, admins and the auditor get the staff view (reporter's contact details, who is assigned). */
    public static boolean seesStaffView(AppUserDetails user) {
        return user != null && user.getRole() != Role.CITIZEN;
    }
}
