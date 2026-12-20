package com.gunasotrack.unit;

import com.gunasotrack.complaint.access.ComplaintAccessPolicy;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.workflow.Actor;
import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ComplaintAccessPolicyTest {

    @Mock
    private StaffAssignmentRepository assignments;

    private ComplaintAccessPolicy policy;
    private Complaint complaint;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        policy = new ComplaintAccessPolicy(assignments);
        Ward ward = new Ward(5, "Ward No. 5");
        ReflectionTestUtils.setField(ward, "id", 50L);
        Department water = new Department("Water Supply");
        ReflectionTestUtils.setField(water, "id", 60L);
        complaint = BeanUtils.instantiateClass(Complaint.class);
        ReflectionTestUtils.setField(complaint, "ward", ward);
        ReflectionTestUtils.setField(complaint, "department", water);
        ReflectionTestUtils.setField(complaint, "reporter", user(Role.CITIZEN));
    }

    private User user(Role role) {
        User user = new User("U", role + "" + nextId + "@test.local", null, "hash", role, Instant.now());
        ReflectionTestUtils.setField(user, "id", nextId++);
        return user;
    }

    private static AppUserDetails signedIn(User user) {
        return new AppUserDetails(user, Instant.now());
    }

    @Test
    void citizensSeeOnlyTheirOwnComplaints() {
        assertThat(policy.canView(signedIn(complaint.getReporter()), complaint)).isTrue();
        assertThat(policy.canView(signedIn(user(Role.CITIZEN)), complaint)).isFalse();
        assertThat(policy.canView(null, complaint)).isFalse();
    }

    @Test
    void adminsAndAuditorsSeeEverything() {
        assertThat(policy.canView(signedIn(user(Role.ADMIN)), complaint)).isTrue();
        assertThat(policy.canView(signedIn(user(Role.AUDITOR)), complaint)).isTrue();
    }

    @Test
    void wardOfficersSeeTheirWardAndDepartmentOnly() {
        User mine = user(Role.WARD_OFFICER);
        User other = user(Role.WARD_OFFICER);
        when(assignments.existsByUserIdAndWardIdAndDepartmentIdAndRoleAndActiveTrue(mine.getId(), 50L, 60L,
                AssignmentRole.OFFICER)).thenReturn(true);

        assertThat(policy.canView(signedIn(mine), complaint)).isTrue();
        assertThat(policy.canView(signedIn(other), complaint)).isFalse();
    }

    @Test
    void departmentHeadsSeeTheirDepartment() {
        User head = user(Role.DEPARTMENT_HEAD);
        when(assignments.existsByUserIdAndDepartmentIdAndRoleAndActiveTrue(head.getId(), 60L, AssignmentRole.HEAD))
                .thenReturn(true);

        assertThat(policy.canView(signedIn(head), complaint)).isTrue();
    }

    @Test
    void fieldStaffSeeOnlyWhatIsAssignedToThem() {
        User staff = user(Role.FIELD_STAFF);
        assertThat(policy.canView(signedIn(staff), complaint)).isFalse();

        ReflectionTestUtils.setField(complaint, "assignedStaff", staff);
        assertThat(policy.canView(signedIn(staff), complaint)).isTrue();
    }

    @Test
    void eachRoleGetsTheActorPartTheStateMachineNeeds() {
        User officer = user(Role.WARD_OFFICER);
        User head = user(Role.DEPARTMENT_HEAD);
        User staff = user(Role.FIELD_STAFF);
        when(assignments.existsByUserIdAndWardIdAndDepartmentIdAndRoleAndActiveTrue(officer.getId(), 50L, 60L,
                AssignmentRole.OFFICER)).thenReturn(true);
        when(assignments.existsByUserIdAndDepartmentIdAndRoleAndActiveTrue(head.getId(), 60L, AssignmentRole.HEAD))
                .thenReturn(true);
        ReflectionTestUtils.setField(complaint, "assignedStaff", staff);

        assertThat(policy.actorsFor(signedIn(complaint.getReporter()), complaint)).containsExactly(Actor.OWNER);
        assertThat(policy.actorsFor(signedIn(officer), complaint)).containsExactly(Actor.WARD_OFFICER);
        assertThat(policy.actorsFor(signedIn(head), complaint)).containsExactly(Actor.DEPARTMENT_HEAD);
        assertThat(policy.actorsFor(signedIn(staff), complaint)).containsExactly(Actor.ASSIGNED_STAFF);
    }

    @Test
    void adminsAuditorsAndOutsidersTakeNoPart() {
        // Admins and the auditor may look (canView) but never act: they get no actor part.
        assertThat(policy.actorsFor(signedIn(user(Role.ADMIN)), complaint)).isEmpty();
        assertThat(policy.actorsFor(signedIn(user(Role.AUDITOR)), complaint)).isEmpty();
        assertThat(policy.actorsFor(signedIn(user(Role.CITIZEN)), complaint)).isEmpty();
        assertThat(policy.actorsFor(signedIn(user(Role.FIELD_STAFF)), complaint)).isEmpty();
        assertThat(policy.actorsFor(null, complaint)).isEmpty();
    }
}
