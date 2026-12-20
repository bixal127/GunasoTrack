package com.gunasotrack.complaint.routing;

import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Decides who is responsible for a new complaint. The rules come from the staff assignments that the admin
 * manages, not from code:
 * <ol>
 *   <li>the category gives the department;</li>
 *   <li>the active ward officer for that ward and department gets it;</li>
 *   <li>if there is none, the department head gets it;</li>
 *   <li>if there is no head either, nobody does yet (logged, and visible to admins).</li>
 * </ol>
 * Deactivated accounts are skipped.
 */
@Service
public class RoutingService {

    private static final Logger log = LoggerFactory.getLogger(RoutingService.class);

    private final StaffAssignmentRepository assignments;

    public RoutingService(StaffAssignmentRepository assignments) {
        this.assignments = assignments;
    }

    public Route route(Ward ward, Department department) {
        Optional<User> officer = activeUser(assignments.findActiveOfficer(ward.getId(), department.getId()));
        if (officer.isPresent()) {
            return new Route(officer.get(), RouteTarget.WARD_OFFICER,
                    "Sent to the " + department.getName() + " officer of " + ward.getName() + ".");
        }
        Optional<User> head = activeUser(assignments.findActiveHead(department.getId()));
        if (head.isPresent()) {
            return new Route(head.get(), RouteTarget.DEPARTMENT_HEAD,
                    "No ward officer for this ward, so sent to the head of " + department.getName() + ".");
        }
        log.warn("No active officer or head for ward {} / department {}: complaint left unassigned",
                ward.getWardNo(), department.getName());
        return new Route(null, RouteTarget.NOBODY,
                "Waiting for the municipality to assign it (no officer is set up for this ward and department).");
    }

    private static Optional<User> activeUser(Optional<StaffAssignment> assignment) {
        return assignment.map(StaffAssignment::getUser).filter(User::isActive);
    }

    public enum RouteTarget { WARD_OFFICER, DEPARTMENT_HEAD, NOBODY }

    /** {@code officer} is null when target is NOBODY. {@code explanation} contains no personal names. */
    public record Route(User officer, RouteTarget target, String explanation) {
    }
}
