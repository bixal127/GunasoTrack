package com.gunasotrack.unit;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.organisation.StaffAssignmentService;
import com.gunasotrack.security.SessionTerminator;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserAdminService;
import com.gunasotrack.user.UserRepository;
import com.gunasotrack.user.api.UserAdminDtos.UserCreateRequest;
import com.gunasotrack.user.api.UserAdminDtos.UserUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * There is no transaction in these tests, so "after commit" actions (ending sessions) run straight away and can be
 * checked directly.
 */
@ExtendWith(MockitoExtension.class)
class UserAdminServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T05:00:00Z");
    private static final Long ADMIN_ID = 1L;

    @Mock
    private UserRepository users;
    @Mock
    private StaffAssignmentService assignments;
    @Mock
    private SessionTerminator sessionTerminator;
    @Mock
    private PasswordEncoder passwordEncoder;

    private UserAdminService service;

    @BeforeEach
    void setUp() {
        service = new UserAdminService(users, assignments, sessionTerminator, passwordEncoder,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private User stored(Role role, Long id) {
        User user = new User("Gita Adhikari", "gita" + id + "@test.local", null, "hash", role, NOW);
        ReflectionTestUtils.setField(user, "id", id);
        when(users.findById(id)).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    void citizensAreNotCreatedByAdministrators() {
        assertThatThrownBy(() -> service.create(
                new UserCreateRequest("A", "a@test.local", null, Role.CITIZEN, "Secret@123")))
                .isInstanceOf(BusinessException.class);
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void aStaffAccountNeedsAFreeEmail() {
        when(users.existsByEmail("taken@test.local")).thenReturn(true);

        assertThatThrownBy(() -> service.create(
                new UserCreateRequest("A", "Taken@Test.local", null, Role.FIELD_STAFF, "Secret@123")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void anAdministratorCannotDeactivateThemselves() {
        stored(Role.ADMIN, ADMIN_ID);

        assertThatThrownBy(() -> service.update(ADMIN_ID, new UserUpdateRequest("Me", null, Role.ADMIN, false), ADMIN_ID))
                .isInstanceOf(BusinessException.class).hasMessageContaining("your own");
    }

    @Test
    void anAdministratorCannotChangeTheirOwnRole() {
        stored(Role.ADMIN, ADMIN_ID);

        assertThatThrownBy(() -> service.update(ADMIN_ID, new UserUpdateRequest("Me", null, Role.AUDITOR, true), ADMIN_ID))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void anAdministratorMayStillEditTheirOwnNameAndPhone() {
        stored(Role.ADMIN, ADMIN_ID);

        var saved = service.update(ADMIN_ID, new UserUpdateRequest(" New Name ", "9800000000", Role.ADMIN, true), ADMIN_ID);

        assertThat(saved.fullName()).isEqualTo("New Name");
        assertThat(saved.phone()).isEqualTo("9800000000");
        verify(sessionTerminator, never()).signOutEverywhere(anyLong(), anyString());
    }

    @Test
    void changingARoleSwitchesOffAssignmentsAndSignsThePersonOut() {
        User officer = stored(Role.WARD_OFFICER, 7L);

        var saved = service.update(7L, new UserUpdateRequest("Gita Adhikari", null, Role.FIELD_STAFF, true), ADMIN_ID);

        assertThat(saved.role()).isEqualTo(Role.FIELD_STAFF);
        verify(assignments).deactivateAllFor(7L);
        verify(sessionTerminator).signOutEverywhere(7L, officer.getEmail());
    }

    @Test
    void deactivatingAnAccountSignsThePersonOut() {
        User staff = stored(Role.FIELD_STAFF, 8L);

        service.update(8L, new UserUpdateRequest("Ram Thapa", null, Role.FIELD_STAFF, false), ADMIN_ID);

        assertThat(staff.isActive()).isFalse();
        verify(sessionTerminator).signOutEverywhere(8L, staff.getEmail());
        verify(assignments, never()).deactivateAllFor(anyLong());
    }

    @Test
    void citizensAndStaffNeverSwapRoles() {
        stored(Role.CITIZEN, 9L);
        assertThatThrownBy(() -> service.update(9L, new UserUpdateRequest("C", null, Role.WARD_OFFICER, true), ADMIN_ID))
                .isInstanceOf(BusinessException.class);

        stored(Role.FIELD_STAFF, 10L);
        assertThatThrownBy(() -> service.update(10L, new UserUpdateRequest("S", null, Role.CITIZEN, true), ADMIN_ID))
                .isInstanceOf(BusinessException.class);
    }
}
