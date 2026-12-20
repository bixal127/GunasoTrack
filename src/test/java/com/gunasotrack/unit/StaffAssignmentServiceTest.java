package com.gunasotrack.unit;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.DepartmentRepository;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.StaffAssignmentService;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.organisation.api.OrganisationDtos.AssignmentRequest;
import com.gunasotrack.organisation.api.OrganisationDtos.AssignmentResponse;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StaffAssignmentServiceTest {

    @Mock
    private StaffAssignmentRepository assignments;
    @Mock
    private UserRepository users;
    @Mock
    private WardRepository wards;
    @Mock
    private DepartmentRepository departments;

    private StaffAssignmentService service;
    private Ward ward5;
    private Department water;

    @BeforeEach
    void setUp() {
        service = new StaffAssignmentService(assignments, users, wards, departments);
        ward5 = withId(new Ward(5, "Ward No. 5"), 50L);
        water = withId(new Department("Water Supply"), 60L);
        lenient().when(wards.findById(50L)).thenReturn(Optional.of(ward5));
        lenient().when(departments.findById(60L)).thenReturn(Optional.of(water));
        lenient().when(assignments.save(any(StaffAssignment.class))).thenAnswer(call -> call.getArgument(0));
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private User user(Role role, long id) {
        User user = withId(new User("Test " + role, role.name().toLowerCase() + id + "@test.local", null, "hash", role,
                Instant.now()), id);
        lenient().when(users.findById(id)).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    void eachStaffRoleGetsItsOwnKindOfAssignment() {
        assertThat(StaffAssignmentService.assignmentRoleFor(Role.WARD_OFFICER)).contains(AssignmentRole.OFFICER);
        assertThat(StaffAssignmentService.assignmentRoleFor(Role.FIELD_STAFF)).contains(AssignmentRole.FIELD_STAFF);
        assertThat(StaffAssignmentService.assignmentRoleFor(Role.DEPARTMENT_HEAD)).contains(AssignmentRole.HEAD);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"CITIZEN", "ADMIN", "AUDITOR"})
    void citizensAdminsAndAuditorsCannotBeAssigned(Role role) {
        user(role, 1L);

        assertThatThrownBy(() -> service.assign(new AssignmentRequest(1L, 50L, 60L)))
                .isInstanceOf(BusinessException.class);
        verify(assignments, never()).save(any());
    }

    @Test
    void anOfficerIsAssignedToOneWardAndDepartment() {
        user(Role.WARD_OFFICER, 1L);

        AssignmentResponse response = service.assign(new AssignmentRequest(1L, 50L, 60L));

        assertThat(response.role()).isEqualTo(AssignmentRole.OFFICER);
        assertThat(response.wardNo()).isEqualTo(5);
        assertThat(response.departmentName()).isEqualTo("Water Supply");
    }

    @Test
    void anOfficerNeedsAWard() {
        user(Role.WARD_OFFICER, 1L);

        assertThatThrownBy(() -> service.assign(new AssignmentRequest(1L, null, 60L)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("ward");
    }

    @Test
    void aDepartmentHeadMayNotHaveAWard() {
        user(Role.DEPARTMENT_HEAD, 1L);

        assertThatThrownBy(() -> service.assign(new AssignmentRequest(1L, 50L, 60L)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("every ward");
    }

    @Test
    void aWardHasOnlyOneOfficerPerDepartment() {
        User first = user(Role.WARD_OFFICER, 1L);
        user(Role.WARD_OFFICER, 2L);
        when(assignments.findActiveOfficer(50L, 60L))
                .thenReturn(Optional.of(StaffAssignment.officer(first, ward5, water)));

        assertThatThrownBy(() -> service.assign(new AssignmentRequest(2L, 50L, 60L)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already the Water Supply officer");
    }

    @Test
    void aDepartmentHasOnlyOneHead() {
        User first = user(Role.DEPARTMENT_HEAD, 1L);
        user(Role.DEPARTMENT_HEAD, 2L);
        when(assignments.findActiveHead(60L)).thenReturn(Optional.of(StaffAssignment.head(first, water)));

        assertThatThrownBy(() -> service.assign(new AssignmentRequest(2L, null, 60L)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already the head");
    }

    @Test
    void manyFieldStaffMayWorkInTheSameWardAndDepartment() {
        user(Role.FIELD_STAFF, 2L);

        assertThat(service.assign(new AssignmentRequest(2L, 50L, 60L)).role()).isEqualTo(AssignmentRole.FIELD_STAFF);
        verify(assignments, never()).findActiveOfficer(any(), any());
    }

    @Test
    void anOldSwitchedOffAssignmentIsTurnedBackOnWithTheCurrentRole() {
        User user = user(Role.FIELD_STAFF, 1L);
        StaffAssignment old = StaffAssignment.officer(user, ward5, water);   // from when they were an officer
        old.setActive(false);
        when(assignments.findExisting(1L, 50L, 60L)).thenReturn(Optional.of(old));

        AssignmentResponse response = service.assign(new AssignmentRequest(1L, 50L, 60L));

        assertThat(old.isActive()).isTrue();
        assertThat(response.role()).isEqualTo(AssignmentRole.FIELD_STAFF);
        verify(assignments, never()).save(any());
    }

    @Test
    void theSameActiveAssignmentCannotBeAddedTwice() {
        User user = user(Role.FIELD_STAFF, 1L);
        when(assignments.findExisting(1L, 50L, 60L))
                .thenReturn(Optional.of(StaffAssignment.fieldStaff(user, ward5, water)));

        assertThatThrownBy(() -> service.assign(new AssignmentRequest(1L, 50L, 60L)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void deactivatedAccountsAndWardsCannotBeAssigned() {
        User inactive = user(Role.FIELD_STAFF, 1L);
        inactive.setActive(false);
        assertThatThrownBy(() -> service.assign(new AssignmentRequest(1L, 50L, 60L)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("deactivated");

        user(Role.FIELD_STAFF, 2L);
        ward5.setActive(false);
        assertThatThrownBy(() -> service.assign(new AssignmentRequest(2L, 50L, 60L)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Ward No. 5 is deactivated");
    }
}
