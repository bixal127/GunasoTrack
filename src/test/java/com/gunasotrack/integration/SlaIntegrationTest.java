package com.gunasotrack.integration;

import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
import com.gunasotrack.sla.time.BusinessCalendarProvider;
import com.gunasotrack.sla.time.BusinessTimeCalculator;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The SLA engine against the real database: deadlines, the live status and countdown, time on hold, and the
 * office calendar cache. Tests that need exact times use a 24/7 rule and move stored times back, so they pass
 * at any time of day; working-time arithmetic itself is unit-tested in BusinessTimeCalculatorTest.
 */
class SlaIntegrationTest extends IntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private SlaRuleRepository slaRules;
    @Autowired
    private StaffAssignmentRepository assignments;
    @Autowired
    private ComplaintService complaintService;
    @Autowired
    private BusinessCalendarProvider calendars;
    @Autowired
    private JdbcTemplate jdbc;

    private Ward ward;
    private Department department;
    private User citizen;
    private User officer;
    private User staff;

    @BeforeEach
    void setUp() {
        ward = createWard();
        department = createDepartment();
        citizen = createUser(Role.CITIZEN);
        officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, ward, department));
        staff = createUser(Role.FIELD_STAFF);
        assignments.save(StaffAssignment.fieldStaff(staff, ward, department));
    }

    private long fileUnder(boolean officeHours) {
        Category category = categories.save(new Category("Category " + UUID.randomUUID(), department, Priority.HIGH));
        slaRules.save(new SlaRule(category, 1, Priority.HIGH, Duration.ofHours(4), Duration.ofHours(14), officeHours,
                Instant.now(), null, Instant.now()));
        return complaintService.file(new FileComplaintRequest(category.getId(), ward.getId(), "Street light out",
                "The light has been off for a week.", "Main road"), List.of(), null, citizen.getId()).id();
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("select * from complaints where id = ?", id);
    }

    /** As if the SLA cycle (and so both 24/7 deadlines) had started this many minutes earlier. */
    private void startedMinutesAgo(long id, int minutes) {
        jdbc.update(portable("""
                update complaints set sla_cycle_started_at = sla_cycle_started_at - interval ? minute,
                       first_response_due_at = first_response_due_at - interval ? minute,
                       resolution_due_at = resolution_due_at - interval ? minute
                 where id = ?"""), minutes, minutes, minutes, id);
    }

    private ResultActions act(User user, long id, ComplaintAction action, String note, Long assigneeId) throws Exception {
        long version = jdbc.queryForObject("select version from complaints where id = ?", Long.class, id);
        String body = """
                {"action":"%s","note":%s,"assigneeId":%s,"version":%d}""".formatted(action,
                note == null ? "null" : "\"" + note + "\"", assigneeId, version);
        return mvc.perform(post("/api/v1/complaints/{id}/transitions", id).with(user(principal(user))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(Object storedUtc) {
        return (utcTime(storedUtc)).toInstant(ZoneOffset.UTC);
    }

    @Test
    void aTwentyFourSevenRuleCountsPlainHours() {
        Map<String, Object> c = row(fileUnder(false));
        Instant start = instant(c.get("sla_cycle_started_at"));
        assertThat(Duration.between(start, instant(c.get("first_response_due_at")))).isEqualTo(Duration.ofHours(4));
        assertThat(Duration.between(start, instant(c.get("resolution_due_at")))).isEqualTo(Duration.ofHours(14));
    }

    @Test
    void anOfficeHoursRuleCountsOnlyOfficeHours() {
        Map<String, Object> c = row(fileUnder(true));
        Instant start = instant(c.get("sla_cycle_started_at"));
        Instant due = instant(c.get("resolution_due_at"));
        // 14 hours of work never fit in 14 clock hours with a 7-hour working day.
        assertThat(Duration.between(start, due)).isGreaterThan(Duration.ofHours(14));
        assertThat(BusinessTimeCalculator.workingDurationBetween(start, due, calendars.current()))
                .isCloseTo(Duration.ofHours(14), Duration.ofMillis(1));
    }

    @Test
    void theStatusAndCountdownAreLive() throws Exception {
        long id = fileUnder(false);
        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.slaStatus").value("ON_TRACK"))
                .andExpect(jsonPath("$.sla.deadline").value("First response"))
                .andExpect(jsonPath("$.sla.officeHoursOnly").value(false));

        startedMinutesAgo(id, 185);   // 3 h 05 of a 4-hour first response: 77%
        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.slaStatus").value("AT_RISK"))
                .andExpect(jsonPath("$.slaStatusLabel").value("At risk"))
                .andExpect(jsonPath("$.sla.percentUsed").value(77))
                .andExpect(jsonPath("$.sla.workingMinutesLeft").value(54));
        mvc.perform(get("/api/v1/complaints/mine").with(user(principal(citizen))))
                .andExpect(jsonPath("$.content[0].slaStatus").value("AT_RISK"));

        startedMinutesAgo(id, 120);   // 5 h 05: overdue
        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.slaStatus").value("BREACHED"))
                .andExpect(jsonPath("$.sla.workingMinutesLeft").value(lessThan(-60)));
        mvc.perform(get("/api/v1/public/track/{t}", row(id).get("ticket_no")))
                .andExpect(jsonPath("$.slaStatus").value("BREACHED"));
    }

    @Test
    void afterTheFirstResponseTheFixDeadlineRunsAndTheStoredStatusFollows() throws Exception {
        long id = fileUnder(false);
        startedMinutesAgo(id, 185);
        // The stored status is a snapshot from filing until something happens.
        assertThat(row(id).get("sla_status")).isEqualTo("ON_TRACK");

        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId())
                .andExpect(jsonPath("$.sla.deadline").value("Fix"))
                .andExpect(jsonPath("$.sla.percentUsed").value(22))   // 3 h 05 of 14 h
                .andExpect(jsonPath("$.slaStatus").value("ON_TRACK"));

        startedMinutesAgo(id, 11 * 60);   // now 14 h 05 into the cycle
        act(staff, id, ComplaintAction.START_WORK, null, null).andExpect(jsonPath("$.slaStatus").value("BREACHED"));
        assertThat(row(id).get("sla_status")).isEqualTo("BREACHED");

        // Resolving after the deadline records the final outcome; the countdown stops.
        act(officer, id, ComplaintAction.RESOLVE, "Bulb replaced", null)
                .andExpect(jsonPath("$.slaStatus").value("MISSED"))
                .andExpect(jsonPath("$.sla").value(nullValue()));
    }

    @Test
    void onHoldTheClockStopsAndResumingMovesTheDeadlineByTheWorkingTimeOnHold() throws Exception {
        long id = fileUnder(true);
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId()).andExpect(status().isOk());
        act(staff, id, ComplaintAction.START_WORK, null, null).andExpect(status().isOk());
        act(officer, id, ComplaintAction.PUT_ON_HOLD, "Waiting for a new bulb", null)
                .andExpect(jsonPath("$.sla.paused").value(true));

        // As if on hold for the last 3 days: at least two working days fall inside, whatever today is.
        jdbc.update(portable("update complaints set paused_at = paused_at - interval 3 day where id = ?"), id);
        Map<String, Object> before = row(id);
        Instant pausedAt = instant(before.get("paused_at"));
        Instant oldDue = instant(before.get("resolution_due_at"));

        act(officer, id, ComplaintAction.RESUME, null, null).andExpect(jsonPath("$.sla.paused").value(false));
        Map<String, Object> after = row(id);
        Instant resumedAt = instant(after.get("updated_at"));
        Duration onHold = BusinessTimeCalculator.workingDurationBetween(pausedAt, resumedAt, calendars.current());

        assertThat(onHold).isGreaterThanOrEqualTo(Duration.ofHours(7));
        assertThat(((Number) after.get("paused_total_minutes")).longValue()).isEqualTo(onHold.toMinutes());
        assertThat(utcTime(after.get("resolution_due_at"))).isCloseTo(
                utc(BusinessTimeCalculator.addWorkingDuration(oldDue, onHold, calendars.current())),
                within(1, ChronoUnit.SECONDS));
    }

    @Test
    void aRejectedComplaintHasNoDeadlineAnyMore() throws Exception {
        long id = fileUnder(false);
        act(officer, id, ComplaintAction.REJECT, "Not a municipal matter", null)
                .andExpect(jsonPath("$.slaStatus").value(nullValue()))
                .andExpect(jsonPath("$.sla").value(nullValue()));
    }

    @Test
    void aHolidayAddedByTheAdminIsUsedAtOnce() throws Exception {
        LocalDate day = LocalDate.of(2099, 3, 17);   // far away, so no other test is affected
        assertThat(calendars.current().hoursOn(day)).isPresent();   // a Tuesday, a normal working day
        User admin = createUser(Role.ADMIN);

        String body = mvc.perform(post("/api/v1/admin/holidays").with(user(principal(admin))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2099-03-17\",\"name\":\"Test day\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertThat(calendars.current().hoursOn(day)).isEmpty();

        long holidayId = Long.parseLong(body.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
        mvc.perform(delete("/api/v1/admin/holidays/{id}", holidayId).with(user(principal(admin))).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(calendars.current().hoursOn(day)).isPresent();
    }
}
