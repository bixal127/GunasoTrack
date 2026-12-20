package com.gunasotrack.report;

import com.gunasotrack.common.error.ForbiddenException;
import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.security.AppUserDetails;

import java.util.List;

/**
 * Which departments a user's reports cover: everything for admins and the auditor, their own departments for a
 * department head (design §API). Anyone else gets 403.
 */
public record ReportScope(boolean all, List<Long> departmentIds) {

    public static ReportScope of(AppUserDetails user, StaffAssignmentRepository assignments) {
        return switch (user.getRole()) {
            case ADMIN, AUDITOR -> new ReportScope(true, List.of());
            case DEPARTMENT_HEAD -> new ReportScope(false, assignments.findActiveForUser(user.getId()).stream()
                    .filter(a -> a.getRole() == AssignmentRole.HEAD).map(a -> a.getDepartment().getId())
                    .distinct().toList());
            default -> throw new ForbiddenException("Reports are for department heads, admins and the auditor.");
        };
    }

    /** For the queries' IN clause, which can't be empty: -1 matches no department. */
    public List<Long> ids() {
        return departmentIds.isEmpty() ? List.of(-1L) : departmentIds;
    }

    /** Narrows to one department, which must be inside the scope. */
    public ReportScope only(Long departmentId) {
        if (departmentId == null) {
            return this;
        }
        if (!all && !departmentIds.contains(departmentId)) {
            throw new ForbiddenException("You can report on your own department only.");
        }
        return new ReportScope(false, List.of(departmentId));
    }
}
