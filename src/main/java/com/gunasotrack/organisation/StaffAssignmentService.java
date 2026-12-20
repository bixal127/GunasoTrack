package com.gunasotrack.organisation;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.organisation.api.OrganisationDtos.AssignmentRequest;
import com.gunasotrack.organisation.api.OrganisationDtos.AssignmentResponse;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Which wards and departments each staff member covers. Routing (who gets a new complaint) and record-level access
 * (who may see it) both read these rows, so the rules here keep them unambiguous:
 * <ul>
 *   <li>the kind of assignment follows from the user's role;</li>
 *   <li>a department head covers every ward (no ward), anyone else covers exactly one ward;</li>
 *   <li>a department has at most one active head, and a ward has at most one active officer per department.</li>
 * </ul>
 * Assignments are switched off, never deleted, so the history of who covered what is kept.
 */
@Service
@Transactional
public class StaffAssignmentService {

    private final StaffAssignmentRepository assignments;
    private final UserRepository users;
    private final WardRepository wards;
    private final DepartmentRepository departments;

    public StaffAssignmentService(StaffAssignmentRepository assignments, UserRepository users, WardRepository wards,
                                  DepartmentRepository departments) {
        this.assignments = assignments;
        this.users = users;
        this.wards = wards;
        this.departments = departments;
    }

    /** The assignment kind for a role, or empty if the role has no assignments (citizen, admin, auditor). */
    public static Optional<AssignmentRole> assignmentRoleFor(Role role) {
        return switch (role) {
            case WARD_OFFICER -> Optional.of(AssignmentRole.OFFICER);
            case FIELD_STAFF -> Optional.of(AssignmentRole.FIELD_STAFF);
            case DEPARTMENT_HEAD -> Optional.of(AssignmentRole.HEAD);
            case CITIZEN, ADMIN, AUDITOR -> Optional.empty();
        };
    }

    @Transactional(readOnly = true)
    public List<AssignmentResponse> listForUser(Long userId) {
        if (!users.existsById(userId)) {
            throw new NotFoundException("User not found.");
        }
        return assignments.findAllForUser(userId).stream().map(AssignmentResponse::from).toList();
    }

    public AssignmentResponse assign(AssignmentRequest request) {
        User user = users.findById(request.userId()).orElseThrow(() -> new NotFoundException("User not found."));
        AssignmentRole role = assignmentRoleFor(user.getRole()).orElseThrow(() -> new BusinessException(
                "Only field staff, ward officers and department heads cover wards and departments."));
        if (!user.isActive()) {
            throw new BusinessException("This account is deactivated. Activate it before assigning work to it.");
        }
        Department department = departments.findById(request.departmentId())
                .orElseThrow(() -> new NotFoundException("Department not found."));
        if (!department.isActive()) {
            throw new BusinessException("The department " + department.getName() + " is deactivated.");
        }

        Ward ward = null;
        if (role == AssignmentRole.HEAD) {
            if (request.wardId() != null) {
                throw new BusinessException("A department head covers every ward: leave the ward empty.");
            }
            assignments.findActiveHead(department.getId())
                    .filter(head -> !head.getUser().getId().equals(user.getId()))
                    .ifPresent(head -> {
                        throw new ConflictException(head.getUser().getFullName() + " is already the head of "
                                + department.getName() + ". Remove that assignment first.");
                    });
        } else {
            if (request.wardId() == null) {
                throw new BusinessException("Choose the ward this person works in.");
            }
            ward = wards.findById(request.wardId()).orElseThrow(() -> new NotFoundException("Ward not found."));
            if (!ward.isActive()) {
                throw new BusinessException("Ward No. " + ward.getWardNo() + " is deactivated.");
            }
            if (role == AssignmentRole.OFFICER) {
                Ward w = ward;
                assignments.findActiveOfficer(ward.getId(), department.getId())
                        .filter(officer -> !officer.getUser().getId().equals(user.getId()))
                        .ifPresent(officer -> {
                            throw new ConflictException(officer.getUser().getFullName() + " is already the "
                                    + department.getName() + " officer for Ward No. " + w.getWardNo()
                                    + ". Remove that assignment first.");
                        });
            }
        }

        Optional<StaffAssignment> existing = assignments.findExisting(user.getId(), request.wardId(), department.getId());
        if (existing.isPresent()) {
            StaffAssignment assignment = existing.get();
            if (assignment.isActive()) {
                throw new ConflictException("This person already has this assignment.");
            }
            assignment.reactivate(role);
            return AssignmentResponse.from(assignment);
        }
        return AssignmentResponse.from(assignments.save(StaffAssignment.create(user, ward, department, role)));
    }

    /** Switches an assignment off. Doing it twice is harmless. */
    public void remove(Long assignmentId) {
        StaffAssignment assignment = assignments.findById(assignmentId)
                .orElseThrow(() -> new NotFoundException("Assignment not found."));
        assignment.setActive(false);
    }

    /** Used when a user's role changes: their old assignments no longer fit the new role. */
    public int deactivateAllFor(Long userId) {
        List<StaffAssignment> active = assignments.findActiveForUser(userId);
        active.forEach(a -> a.setActive(false));
        return active.size();
    }
}
