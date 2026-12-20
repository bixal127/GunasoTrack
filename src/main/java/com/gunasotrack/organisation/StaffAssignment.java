package com.gunasotrack.organisation;

import com.gunasotrack.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Says which ward and department a staff member covers. Routing and record-level access both read this table.
 * A department head has no ward: they cover the department everywhere.
 */
@Entity
@Table(name = "staff_assignments")
public class StaffAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ward_id")
    private Ward ward;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id")
    private Department department;

    @Enumerated(EnumType.STRING)
    @Column(name = "role_in_assignment", nullable = false, length = 20)
    private AssignmentRole role;

    @Column(nullable = false)
    private boolean active = true;

    protected StaffAssignment() {
    }

    private StaffAssignment(User user, Ward ward, Department department, AssignmentRole role) {
        this.user = user;
        this.ward = ward;
        this.department = department;
        this.role = role;
    }

    public static StaffAssignment officer(User user, Ward ward, Department department) {
        return new StaffAssignment(user, ward, department, AssignmentRole.OFFICER);
    }

    public static StaffAssignment fieldStaff(User user, Ward ward, Department department) {
        return new StaffAssignment(user, ward, department, AssignmentRole.FIELD_STAFF);
    }

    public static StaffAssignment head(User user, Department department) {
        return new StaffAssignment(user, null, department, AssignmentRole.HEAD);
    }

    public static StaffAssignment create(User user, Ward ward, Department department, AssignmentRole role) {
        return new StaffAssignment(user, ward, department, role);
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    /** Turns an old, inactive row back on. The role may differ if the user's role changed in between. */
    public void reactivate(AssignmentRole role) {
        this.role = role;
        this.active = true;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public Ward getWard() { return ward; }
    public Department getDepartment() { return department; }
    public AssignmentRole getRole() { return role; }
    public boolean isActive() { return active; }
}
