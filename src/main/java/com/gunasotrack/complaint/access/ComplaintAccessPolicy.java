package com.gunasotrack.complaint.access;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.Role;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Record-level security: may this user see this complaint? Every service that reads a complaint asks here.
 * A complaint the user may not see is reported as "not found" (design D1), so its existence isn't revealed.
 *
 * <p>Phase 4 adds {@code canAct}, which decides who may change a complaint.
 */
@Component
public class ComplaintAccessPolicy {

    private final StaffAssignmentRepository assignments;

    public ComplaintAccessPolicy(StaffAssignmentRepository assignments) {
        this.assignments = assignments;
    }

    public boolean canView(AppUserDetails user, Complaint complaint) {
        if (user == null) {
            return false;
        }
        Long userId = user.getId();
        return switch (user.getRole()) {
            // The municipality's IT admin and the Mayor's Office see everything.
            case ADMIN, AUDITOR -> true;
            // Citizens see their own complaints (complaints they follow are added in Phase 8).
            case CITIZEN -> Objects.equals(complaint.getReporter().getId(), userId);
            // Field staff see only what is assigned to them.
            case FIELD_STAFF -> complaint.getAssignedStaff() != null
                    && Objects.equals(complaint.getAssignedStaff().getId(), userId);
            // Ward officers see their own wards, for the departments they cover.
            case WARD_OFFICER -> assignments.existsByUserIdAndWardIdAndDepartmentIdAndRoleAndActiveTrue(
                    userId, complaint.getWard().getId(), complaint.getDepartment().getId(), AssignmentRole.OFFICER);
            // Department heads see their department in every ward.
            case DEPARTMENT_HEAD -> assignments.existsByUserIdAndDepartmentIdAndRoleAndActiveTrue(
                    userId, complaint.getDepartment().getId(), AssignmentRole.HEAD);
        };
    }

    /** Municipal staff, admins and the auditor get the staff view (reporter's contact details, who is assigned). */
    public static boolean seesStaffView(AppUserDetails user) {
        return user != null && user.getRole() != Role.CITIZEN;
    }
}
