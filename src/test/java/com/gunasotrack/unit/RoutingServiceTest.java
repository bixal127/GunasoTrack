package com.gunasotrack.unit;

import com.gunasotrack.complaint.routing.RoutingService;
import com.gunasotrack.complaint.routing.RoutingService.Route;
import com.gunasotrack.complaint.routing.RoutingService.RouteTarget;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoutingServiceTest {

    @Mock
    private StaffAssignmentRepository assignments;

    private RoutingService routing;
    private Ward ward5;
    private Department water;

    @BeforeEach
    void setUp() {
        routing = new RoutingService(assignments);
        ward5 = new Ward(5, "Ward No. 5");
        ReflectionTestUtils.setField(ward5, "id", 50L);
        water = new Department("Water Supply");
        ReflectionTestUtils.setField(water, "id", 60L);
        lenient().when(assignments.findActiveOfficer(50L, 60L)).thenReturn(Optional.empty());
        lenient().when(assignments.findActiveHead(60L)).thenReturn(Optional.empty());
    }

    private static User user(Role role) {
        return new User("Staff", role + "@test.local", null, "hash", role, Instant.now());
    }

    @Test
    void theWardOfficerForTheDepartmentGetsIt() {
        User officer = user(Role.WARD_OFFICER);
        when(assignments.findActiveOfficer(50L, 60L)).thenReturn(Optional.of(StaffAssignment.officer(officer, ward5, water)));

        Route route = routing.route(ward5, water);

        assertThat(route.officer()).isSameAs(officer);
        assertThat(route.target()).isEqualTo(RouteTarget.WARD_OFFICER);
        assertThat(route.explanation()).isEqualTo("Sent to the Water Supply officer of Ward No. 5.");
    }

    @Test
    void withoutAWardOfficerTheDepartmentHeadGetsIt() {
        User head = user(Role.DEPARTMENT_HEAD);
        when(assignments.findActiveHead(60L)).thenReturn(Optional.of(StaffAssignment.head(head, water)));

        Route route = routing.route(ward5, water);

        assertThat(route.officer()).isSameAs(head);
        assertThat(route.target()).isEqualTo(RouteTarget.DEPARTMENT_HEAD);
    }

    @Test
    void aDeactivatedOfficerIsSkipped() {
        User officer = user(Role.WARD_OFFICER);
        officer.setActive(false);
        User head = user(Role.DEPARTMENT_HEAD);
        when(assignments.findActiveOfficer(50L, 60L)).thenReturn(Optional.of(StaffAssignment.officer(officer, ward5, water)));
        when(assignments.findActiveHead(60L)).thenReturn(Optional.of(StaffAssignment.head(head, water)));

        assertThat(routing.route(ward5, water).officer()).isSameAs(head);
    }

    @Test
    void withNobodySetUpTheComplaintWaitsUnassigned() {
        Route route = routing.route(ward5, water);

        assertThat(route.officer()).isNull();
        assertThat(route.target()).isEqualTo(RouteTarget.NOBODY);
    }
}
