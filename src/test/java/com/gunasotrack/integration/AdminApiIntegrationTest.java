package com.gunasotrack.integration;

import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The administration API end to end: security, validation, business rules and what ends up in the database. */
class AdminApiIntegrationTest extends IntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private StaffAssignmentRepository assignments;
    @Autowired
    private JdbcTemplate jdbc;

    private User admin;

    @BeforeEach
    void createAdmin() {
        admin = createUser(Role.ADMIN);
    }

    private ResultActions as(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(user(principal(user))).with(csrf()));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** A ward number (the API allows 1 to 999) that no earlier test run has used. */
    private int freeWardNo() {
        int number;
        do {
            number = ThreadLocalRandom.current().nextInt(100, 1000);
        } while (wards.existsByWardNo(number));
        return number;
    }

    // ------------------------------------------------------------------ who may do what

    @Test
    void onlyAdministratorsChangeSetupAndAuditorsMayOnlyRead() throws Exception {
        User auditor = createUser(Role.AUDITOR);
        User officer = createUser(Role.WARD_OFFICER);
        String body = "{\"name\":\"Parks\"}";

        as(auditor, get("/api/v1/admin/departments")).andExpect(status().isOk());
        as(auditor, json(post("/api/v1/admin/departments"), body)).andExpect(status().isForbidden());
        as(officer, get("/api/v1/admin/departments")).andExpect(status().isForbidden());
        as(createUser(Role.CITIZEN), get("/api/v1/admin/users")).andExpect(status().isForbidden());
    }

    @Test
    void theAdministrationPagesAreForAdministratorsOnly() throws Exception {
        for (String page : new String[]{"/admin/users", "/admin/organisation", "/admin/categories", "/admin/calendar"}) {
            as(admin, get(page)).andExpect(status().isOk());
            as(createUser(Role.AUDITOR), get(page)).andExpect(status().isForbidden());
        }
        as(admin, get("/admin")).andExpect(redirectedUrl("/admin/users"));
    }

    // ------------------------------------------------------------------ wards and departments

    @Test
    void wardsAreCreatedOnceAndValidated() throws Exception {
        int number = freeWardNo();
        String body = "{\"wardNo\":" + number + ",\"name\":\"Ward No. " + number + "\"}";

        as(admin, json(post("/api/v1/admin/wards"), body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.wardNo").value(number))
                .andExpect(jsonPath("$.active").value(true));
        as(admin, json(post("/api/v1/admin/wards"), body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Ward No. " + number + " already exists."));
        as(admin, json(post("/api/v1/admin/wards"), "{\"wardNo\":0,\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("wardNo")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")));
    }

    @Test
    void aWardIsRenamedAndDeactivatedButNeverDeleted() throws Exception {
        Ward ward = createWard();

        as(admin, json(put("/api/v1/admin/wards/" + ward.getId()), "{\"name\":\"Renamed\",\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.wardNo").value(ward.getWardNo()));
        as(admin, delete("/api/v1/admin/wards/" + ward.getId())).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void departmentNamesAreUniqueWhateverTheirCase() throws Exception {
        String name = "Dept " + UUID.randomUUID();
        as(admin, json(post("/api/v1/admin/departments"), "{\"name\":\"" + name + "\"}")).andExpect(status().isCreated());
        as(admin, json(post("/api/v1/admin/departments"), "{\"name\":\"" + name.toUpperCase() + "\"}"))
                .andExpect(status().isConflict());
    }

    // ------------------------------------------------------------------ categories and versioned SLA rules

    @Test
    void anSlaChangeAddsAVersionAndKeepsTheOldOneUntouched() throws Exception {
        Department department = createDepartment();
        String name = "Category " + UUID.randomUUID();
        String created = as(admin, json(post("/api/v1/admin/categories"), """
                {"name":"%s","departmentId":%d,"defaultPriority":"HIGH",
                 "sla":{"priority":"HIGH","firstResponseMinutes":240,"resolutionMinutes":840,"useBusinessHours":true}}
                """.formatted(name, department.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currentRule.version").value(1))
                .andExpect(jsonPath("$.currentRule.createdByName").value(admin.getFullName()))
                .andReturn().getResponse().getContentAsString();
        long categoryId = Long.parseLong(created.replaceAll(".*?\"id\":(\\d+).*", "$1"));

        as(admin, json(post("/api/v1/admin/sla-rules"), """
                {"categoryId":%d,"sla":{"priority":"MEDIUM","firstResponseMinutes":120,"resolutionMinutes":420,"useBusinessHours":false}}
                """.formatted(categoryId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(2));

        as(admin, get("/api/v1/admin/sla-rules?categoryId=" + categoryId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].version").value(2))
                .andExpect(jsonPath("$[0].useBusinessHours").value(false))
                .andExpect(jsonPath("$[1].version").value(1))
                .andExpect(jsonPath("$[1].firstResponseMinutes").value(240))
                .andExpect(jsonPath("$[1].resolutionMinutes").value(840));

        // There is no way to change or delete a version.
        as(admin, json(put("/api/v1/admin/sla-rules"), "{}")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void slaDeadlinesAreValidated() throws Exception {
        Department department = createDepartment();
        String base = """
                {"name":"%s","departmentId":%d,"defaultPriority":"LOW",
                 "sla":{"priority":"LOW","firstResponseMinutes":%d,"resolutionMinutes":%d,"useBusinessHours":true}}
                """;

        as(admin, json(post("/api/v1/admin/categories"), base.formatted("C " + UUID.randomUUID(), department.getId(), 0, 60)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sla.firstResponseMinutes"));
        as(admin, json(post("/api/v1/admin/categories"), base.formatted("C " + UUID.randomUUID(), department.getId(), 600, 60)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The resolution deadline can't be shorter than the first-response deadline."));
    }

    // ------------------------------------------------------------------ office hours and holidays

    @Test
    void officeHoursAreReplacedAsAWholeWeek() throws Exception {
        String closedAllWeek = """
                {"days":[{"dayOfWeek":1,"working":false},{"dayOfWeek":2,"working":false},{"dayOfWeek":3,"working":false},
                 {"dayOfWeek":4,"working":false},{"dayOfWeek":5,"working":false},{"dayOfWeek":6,"working":false},
                 {"dayOfWeek":7,"working":false}]}
                """;
        as(admin, json(put("/api/v1/admin/office-hours"), closedAllWeek))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("At least one day of the week must be a working day."));

        String nepaliWeek = """
                {"days":[{"dayOfWeek":1,"working":true,"openTime":"10:00","closeTime":"17:00"},
                 {"dayOfWeek":2,"working":true,"openTime":"10:00","closeTime":"17:00"},
                 {"dayOfWeek":3,"working":true,"openTime":"10:00","closeTime":"17:00"},
                 {"dayOfWeek":4,"working":true,"openTime":"10:00","closeTime":"17:00"},
                 {"dayOfWeek":5,"working":true,"openTime":"10:00","closeTime":"15:00"},
                 {"dayOfWeek":6,"working":false},
                 {"dayOfWeek":7,"working":true,"openTime":"10:00","closeTime":"17:00"}]}
                """;
        as(admin, json(put("/api/v1/admin/office-hours"), nepaliWeek))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[4].dayName").value("Friday"))
                .andExpect(jsonPath("$[4].closeTime").value("15:00:00"))
                .andExpect(jsonPath("$[5].working").value(false));
        // What is stored must be the same wall-clock time, whatever time zone the server runs in.
        assertThat(jdbc.queryForObject("select cast(close_time as char) from office_hours where day_of_week = 5", String.class))
                .startsWith("15:00");

        // Put the usual week back (Friday until 17:00) for the other tests.
        as(admin, json(put("/api/v1/admin/office-hours"), nepaliWeek.replace("15:00", "17:00"))).andExpect(status().isOk());
    }

    @Test
    void aHolidayIsAddedOnceAndCanBeDeleted() throws Exception {
        LocalDate date = LocalDate.of(2090, 1, 1).plusDays(ThreadLocalRandom.current().nextInt(0, 3000));
        String body = "{\"date\":\"" + date + "\",\"name\":\"Test holiday\"}";

        String created = as(admin, json(post("/api/v1/admin/holidays"), body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(created.replaceAll(".*?\"id\":(\\d+).*", "$1"));
        as(admin, json(post("/api/v1/admin/holidays"), body)).andExpect(status().isConflict());
        as(admin, get("/api/v1/admin/holidays?year=" + date.getYear()))
                .andExpect(jsonPath("$[*].date", hasItem(date.toString())));

        as(admin, delete("/api/v1/admin/holidays/" + id)).andExpect(status().isNoContent());
        as(admin, delete("/api/v1/admin/holidays/" + id)).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ users and assignments

    @Test
    void aNewStaffAccountCanSignInAndCitizenAccountsCannotBeCreatedHere() throws Exception {
        String email = "staff-" + UUID.randomUUID() + "@test.local";
        as(admin, json(post("/api/v1/admin/users"), """
                {"fullName":"Ram Thapa","email":"%s","role":"FIELD_STAFF","password":"First@Pass1"}
                """.formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("FIELD_STAFF"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mvc.perform(formLogin("/login").userParameter("email").user(email).password("First@Pass1"))
                .andExpect(redirectedUrl("/dashboard"));

        as(admin, json(post("/api/v1/admin/users"), """
                {"fullName":"A Citizen","email":"c-%s@test.local","role":"CITIZEN","password":"First@Pass1"}
                """.formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theUserListFiltersByRoleAndText() throws Exception {
        User auditor = createUser(Role.AUDITOR);
        as(admin, get("/api/v1/admin/users?role=AUDITOR&q=" + auditor.getEmail().substring(0, 20)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].email").value(auditor.getEmail()));
    }

    @Test
    void administratorsCannotLockThemselvesOut() throws Exception {
        as(admin, json(put("/api/v1/admin/users/" + admin.getId()),
                "{\"fullName\":\"Me\",\"role\":\"ADMIN\",\"active\":false}"))
                .andExpect(status().isBadRequest());
        assertThat(users.findById(admin.getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void wardOfficersAreAssignedOnePerWardAndDepartment() throws Exception {
        User first = createUser(Role.WARD_OFFICER);
        User second = createUser(Role.WARD_OFFICER);
        Ward ward = createWard();
        Department department = createDepartment();
        String body = "{\"userId\":%d,\"wardId\":%d,\"departmentId\":%d}";

        as(admin, json(post("/api/v1/admin/staff-assignments"), body.formatted(first.getId(), ward.getId(), department.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("OFFICER"));
        as(admin, json(post("/api/v1/admin/staff-assignments"), body.formatted(second.getId(), ward.getId(), department.getId())))
                .andExpect(status().isConflict());

        // Once the first officer's assignment is removed, the second can take the ward.
        Long assignmentId = assignments.findActiveOfficer(ward.getId(), department.getId()).orElseThrow().getId();
        as(admin, delete("/api/v1/admin/staff-assignments/" + assignmentId)).andExpect(status().isNoContent());
        as(admin, json(post("/api/v1/admin/staff-assignments"), body.formatted(second.getId(), ward.getId(), department.getId())))
                .andExpect(status().isCreated());
    }

    @Test
    void aDepartmentHeadIsAssignedWithoutAWard() throws Exception {
        User head = createUser(Role.DEPARTMENT_HEAD);
        Department department = createDepartment();

        as(admin, json(post("/api/v1/admin/staff-assignments"),
                "{\"userId\":%d,\"wardId\":%d,\"departmentId\":%d}".formatted(head.getId(), createWard().getId(), department.getId())))
                .andExpect(status().isBadRequest());
        as(admin, json(post("/api/v1/admin/staff-assignments"),
                "{\"userId\":%d,\"departmentId\":%d}".formatted(head.getId(), department.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("HEAD"))
                .andExpect(jsonPath("$.wardNo").doesNotExist());
    }

    @Test
    void changingARoleSwitchesOffTheOldAssignments() throws Exception {
        User officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, createWard(), createDepartment()));

        as(admin, json(put("/api/v1/admin/users/" + officer.getId()),
                "{\"fullName\":\"Now Field Staff\",\"role\":\"FIELD_STAFF\",\"active\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("FIELD_STAFF"));

        assertThat(assignments.findActiveForUser(officer.getId())).isEmpty();
    }

    @Test
    void deactivatingAnAccountEndsItsSessionStraightAway() throws Exception {
        User staff = createUser(Role.FIELD_STAFF);
        Cookie session = mvc.perform(formLogin("/login").userParameter("email").user(staff.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/dashboard"))
                .andReturn().getResponse().getCookie("SESSION");
        assertThat(session).as("Spring Session cookie").isNotNull();
        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(status().isOk());

        as(admin, json(put("/api/v1/admin/users/" + staff.getId()),
                "{\"fullName\":\"Gone\",\"role\":\"FIELD_STAFF\",\"active\":false}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(status().isUnauthorized());
        mvc.perform(formLogin("/login").userParameter("email").user(staff.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/login?disabled"));
    }
}
