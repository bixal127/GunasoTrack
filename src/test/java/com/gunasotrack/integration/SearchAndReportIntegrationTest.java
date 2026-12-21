package com.gunasotrack.integration;

import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 9: the staff list (filters, sorting, who sees what), citizen feedback, the dashboards and the reports.
 * Each test makes its own wards and departments, so other tests' rows never change these numbers.
 */
class SearchAndReportIntegrationTest extends IntegrationTest {

    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");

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
    private JdbcTemplate jdbc;

    private Ward ward;
    private Ward otherWard;
    private Department department;
    private Department otherDepartment;
    private Category category;
    private Category otherCategory;
    private User citizen;
    private User officer;
    private User staff;
    private User head;
    private User admin;

    @BeforeEach
    void setUp() {
        ward = createWard();
        otherWard = createWard();
        department = createDepartment();
        otherDepartment = createDepartment();
        category = newCategory(department, Priority.LOW);
        otherCategory = newCategory(otherDepartment, Priority.LOW);
        citizen = createUser(Role.CITIZEN);
        officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, ward, department));
        staff = createUser(Role.FIELD_STAFF);
        assignments.save(StaffAssignment.fieldStaff(staff, ward, department));
        head = createUser(Role.DEPARTMENT_HEAD);
        assignments.save(StaffAssignment.head(head, department));
        admin = createUser(Role.ADMIN);
    }

    // ------------------------------------------------------------------ helpers

    private Category newCategory(Department dept, Priority priority) {
        Category c = categories.save(new Category("Category " + UUID.randomUUID(), dept, priority));
        slaRules.save(new SlaRule(c, 1, priority, Duration.ofHours(4), Duration.ofHours(14), false,
                Instant.now(), null, Instant.now()));
        return c;
    }

    private long file(String title, Category inCategory, Ward inWard) {
        return complaintService.file(new FileComplaintRequest(inCategory.getId(), inWard.getId(), title,
                "Reported for the search test.", "Main road"), List.of(), null, citizen.getId()).id();
    }

    private long file(String title) {
        return file(title, category, ward);
    }

    private void assignTo(long id, User fieldStaff) {
        jdbc.update("update complaints set status = 'ASSIGNED', assigned_staff_id = ?, first_responded_at = created_at"
                + " where id = ?", fieldStaff.getId(), id);
    }

    /** Filed {@code minutes} ago and resolved now, MET or MISSED; then closed. */
    private void resolvedAfter(long id, int minutes, boolean onTime) {
        jdbc.update(portable("""
                update complaints set resolved_at = created_at, closed_at = created_at,
                       first_responded_at = created_at - interval ? minute,
                       created_at = created_at - interval ? minute,
                       status = 'CLOSED', sla_status = ? where id = ?"""),
                minutes, minutes, onTime ? "MET" : "MISSED", id);
    }

    private String ticket(long id) {
        return jdbc.queryForObject("select ticket_no from complaints where id = ?", String.class, id);
    }

    private ResultActions list(User user, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/complaints").with(user(principal(user)));
        if (!List.of(params).contains("size")) {
            request.param("size", "100");
        }
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request);
    }

    private ResultActions rate(User user, long id, String body) throws Exception {
        return mvc.perform(post("/api/v1/complaints/{id}/feedback", id).with(user(principal(user))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // ------------------------------------------------------------------ who sees what

    @Test
    void eachStaffRoleListsOnlyTheComplaintsItMayOpen() throws Exception {
        long mine = file("Pothole near the temple");
        long otherWardSameDepartment = file("Pothole by the bus park", category, otherWard);
        long otherDepartmentSameWard = file("Street light out", otherCategory, ward);
        assignTo(mine, staff);

        list(officer).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(contains((int) mine)));
        list(head).andExpect(jsonPath("$.content[*].id")
                .value(containsInAnyOrder((int) mine, (int) otherWardSameDepartment)));
        list(staff).andExpect(jsonPath("$.content[*].id").value(contains((int) mine)));
        list(admin, "departmentId", otherDepartment.getId().toString())
                .andExpect(jsonPath("$.content[*].id").value(contains((int) otherDepartmentSameWard)));
        list(citizen).andExpect(status().isForbidden());
    }

    @Test
    void aRowShowsWhatTheListNeedsButNoReporterDetails() throws Exception {
        long id = file("Broken bench in the park");
        assignTo(id, staff);

        list(officer).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].ticketNo").value(ticket(id)))
                .andExpect(jsonPath("$.content[0].statusLabel").value("Assigned"))
                .andExpect(jsonPath("$.content[0].assignedStaffName").value(staff.getFullName()))
                .andExpect(jsonPath("$.content[0].wardNo").value(ward.getWardNo()))
                .andExpect(jsonPath("$.content[0].dueAt").exists())
                .andExpect(jsonPath("$.content[0].reporterEmail").doesNotExist())
                .andExpect(jsonPath("$.content[0].reporterName").doesNotExist());
    }

    // ------------------------------------------------------------------ filters and sorting

    @Test
    void filtersByStatusesPriorityAssignedToMeAndKeyword() throws Exception {
        long fresh = file("Garbage not collected");
        long assigned = file("Drain blocked after rain");
        long closed = file("Garbage pile at the corner");
        assignTo(assigned, staff);
        resolvedAfter(closed, 60, true);
        jdbc.update("update complaints set priority = 'HIGH' where id = ?", assigned);

        list(head, "status", "NEW", "status", "ASSIGNED")
                .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder((int) fresh, (int) assigned)));
        list(head, "priority", "HIGH").andExpect(jsonPath("$.content[*].id").value(contains((int) assigned)));
        list(staff, "assignedToMe", "true").andExpect(jsonPath("$.content[*].id").value(contains((int) assigned)));
        // Words in the title, any case; or the exact ticket number
        list(head, "q", "GARBAGE")
                .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder((int) fresh, (int) closed)));
        list(head, "q", ticket(assigned)).andExpect(jsonPath("$.content[*].id").value(contains((int) assigned)));
        // % and _ are plain characters, not wildcards
        list(head, "q", "%").andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void aComplaintWhoseClockStoppedWithoutAFixMatchesNoLiveDeadlineFilter() throws Exception {
        long running = file("Streetlight off on the corner");
        long onHold = file("Streetlight pole damaged");
        long rejected = file("Streetlight broken in a private yard");
        long merged = file("Streetlight on the corner off again");
        // The stored reading is the last one before the clock stopped: rejected while at risk, merged while overdue.
        jdbc.update("update complaints set sla_status = 'AT_RISK' where id in (?, ?, ?)", running, onHold, rejected);
        jdbc.update("update complaints set status = 'ON_HOLD', paused_at = created_at where id = ?", onHold);
        jdbc.update("update complaints set status = 'REJECTED', first_responded_at = created_at where id = ?", rejected);
        jdbc.update("update complaints set status = 'MERGED', parent_id = ?, sla_status = 'BREACHED' where id = ?",
                running, merged);

        list(head, "slaStatus", "AT_RISK")
                .andExpect(jsonPath("$.content[*].id").value(containsInAnyOrder((int) running, (int) onHold)));
        list(head, "slaStatus", "BREACHED").andExpect(jsonPath("$.totalElements").value(0));
        list(head, "slaStatus", "ON_TRACK").andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void anOverdueComplaintCountsAsOverdueEvenBeforeTheSchedulerUpdatesIt() throws Exception {
        long late = file("Water leak in the lane");
        long fine = file("Water leak by the gate");
        // The deadline passed, but the stored reading still says on track (D12)
        jdbc.update(portable("update complaints set first_response_due_at = first_response_due_at - interval 2 day,"
                + " sla_status = 'ON_TRACK' where id = ?"), late);

        list(head, "slaStatus", "BREACHED").andExpect(jsonPath("$.content[*].id").value(contains((int) late)))
                .andExpect(jsonPath("$.content[0].slaStatus").value("BREACHED"));
        list(head, "slaStatus", "ON_TRACK").andExpect(jsonPath("$.content[*].id").value(contains((int) fine)));
    }

    @Test
    void escalatedOnlyAndTheDateRangeUseNepalDates() throws Exception {
        long escalated = file("Sewer overflow");
        long old = file("Old complaint");
        jdbc.update("update complaints set escalation_level = 2 where id = ?", escalated);
        jdbc.update(portable("update complaints set created_at = created_at - interval 10 day where id = ?"), old);

        list(head, "escalated", "true").andExpect(jsonPath("$.content[*].id").value(contains((int) escalated)));
        LocalDate today = LocalDate.now(NEPAL);
        list(head, "from", today.toString(), "to", today.toString())
                .andExpect(jsonPath("$.content[*].id").value(not(hasItem((int) old))))
                .andExpect(jsonPath("$.content[*].id").value(hasItem((int) escalated)));
        list(head, "to", today.minusDays(5).toString())
                .andExpect(jsonPath("$.content[*].id").value(contains((int) old)));
    }

    @Test
    void sortsByPriorityThenNewestAndByDueSoonest() throws Exception {
        long low = file("First");
        long high = file("Second");
        long medium = file("Third");
        jdbc.update("update complaints set priority = 'HIGH' where id = ?", high);
        jdbc.update("update complaints set priority = 'MEDIUM' where id = ?", medium);
        jdbc.update(portable("update complaints set resolution_due_at = resolution_due_at - interval 1 hour where id = ?"),
                medium);

        list(head, "sort", "PRIORITY")
                .andExpect(jsonPath("$.content[*].id").value(contains((int) high, (int) medium, (int) low)));
        list(head, "sort", "DUE_SOONEST").andExpect(jsonPath("$.content[0].id").value((int) medium));
        list(head, "sort", "OLDEST")
                .andExpect(jsonPath("$.content[*].id").value(contains((int) low, (int) high, (int) medium)));
        list(head, "sort", "PRIORITY", "page", "1", "size", "2")
                .andExpect(jsonPath("$.content[*].id").value(contains((int) low)))
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void theCasesAndReportsPagesOpenForTheRightRoles() throws Exception {
        mvc.perform(get("/staff/complaints").with(user(principal(staff)))).andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"filters\"")));
        mvc.perform(get("/staff/complaints").with(user(principal(citizen)))).andExpect(status().isForbidden());
        mvc.perform(get("/staff/reports").with(user(principal(officer)))).andExpect(status().isForbidden());
        mvc.perform(get("/staff/reports").with(user(principal(head)))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Monthly report (PDF)")));
        // Chart.js is only loaded where there are charts
        mvc.perform(get("/dashboard").with(user(principal(admin))))
                .andExpect(content().string(containsString("chart.umd.min.js")));
        mvc.perform(get("/dashboard").with(user(principal(citizen))))
                .andExpect(content().string(not(containsString("chart.umd.min.js"))));
    }

    // ------------------------------------------------------------------ feedback

    @Test
    void theReporterRatesAClosedComplaintOnce() throws Exception {
        long id = file("Pothole");
        rate(citizen, id, "{\"rating\":4}").andExpect(status().isConflict());   // not closed yet
        resolvedAfter(id, 60, true);

        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.canGiveFeedback").value(true));
        rate(citizen, id, "{\"rating\":4,\"comment\":\" Quick work \"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.rating").value(4)).andExpect(jsonPath("$.comment").value("Quick work"));
        rate(citizen, id, "{\"rating\":5}").andExpect(status().isConflict());
        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.canGiveFeedback").value(false))
                .andExpect(jsonPath("$.feedback.rating").value(4));
    }

    @Test
    void onlyTheReporterRatesAndTheRatingMustBeOneToFive() throws Exception {
        long id = file("Pothole");
        resolvedAfter(id, 60, true);

        rate(createUser(Role.CITIZEN), id, "{\"rating\":3}").andExpect(status().isNotFound());
        rate(head, id, "{\"rating\":3}").andExpect(status().isForbidden());
        rate(citizen, id, "{\"rating\":6}").andExpect(status().isBadRequest());
        rate(citizen, id, "{}").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from feedback where complaint_id = ?", Integer.class, id))
                .isZero();
    }

    @Test
    void aLowRatingIsSentToTheDepartmentHead() throws Exception {
        long low = file("Pothole");
        long good = file("Pothole two");
        resolvedAfter(low, 60, true);
        resolvedAfter(good, 60, true);

        rate(citizen, low, "{\"rating\":2,\"comment\":\"Still broken\"}").andExpect(status().isCreated());
        rate(citizen, good, "{\"rating\":3}").andExpect(status().isCreated());

        List<String> sent = jdbc.queryForList("select message from notifications where user_id = ? and type = ?",
                String.class, head.getId(), "LOW_RATING");
        assertThat(sent).singleElement().asString().contains(ticket(low)).contains("2 out of 5")
                .contains("Still broken");
    }

    // ------------------------------------------------------------------ dashboards

    @Test
    void eachRoleGetsItsOwnDashboard() throws Exception {
        long assigned = file("Drain blocked");
        long overdue = file("Water leak");
        long closed = file("Old pothole");
        assignTo(assigned, staff);
        jdbc.update(portable("update complaints set first_response_due_at = first_response_due_at - interval 2 day where id = ?"),
                overdue);
        resolvedAfter(closed, 120, true);

        summary(citizen).andExpect(jsonPath("$.role").value("CITIZEN"))
                .andExpect(jsonPath("$.stats[0].value").value("2"))        // open
                .andExpect(jsonPath("$.stats[2].value").value("1"));       // closed
        summary(staff).andExpect(jsonPath("$.stats[0].value").value("1"))
                .andExpect(jsonPath("$.queue.rows[*].id").value(contains((int) assigned)));
        summary(officer).andExpect(jsonPath("$.stats[0].value").value("2"))
                .andExpect(jsonPath("$.stats[1].value").value("1"))        // waiting to be assigned
                .andExpect(jsonPath("$.stats[3].value").value("1"))        // overdue
                .andExpect(jsonPath("$.queue.rows[*].id").value(contains((int) overdue)));
        summary(head).andExpect(jsonPath("$.stats[3].value").value("100%"))
                .andExpect(jsonPath("$.critical[*].id").value(contains((int) overdue)))
                .andExpect(jsonPath("$.charts[?(@.id == 'workload')].labels[0]").value(staff.getFullName()));
        summary(admin).andExpect(jsonPath("$.charts[*].id").value(contains("trend", "complianceByDepartment",
                "resolutionByWard", "topCategories", "satisfactionByDepartment", "satisfactionByWard")))
                .andExpect(jsonPath("$.charts[0].labels", hasSize(6)))
                .andExpect(jsonPath("$.critical[*].id").value(hasItem((int) overdue)));
    }

    private ResultActions summary(User user) throws Exception {
        return mvc.perform(get("/api/v1/dashboard/summary").with(user(principal(user)))).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ reports

    @Test
    void complianceAndTimeToFixAreGroupedInTheDatabase() throws Exception {
        long a = file("One");
        long b = file("Two", category, otherWard);
        long c = file("Three");
        long other = file("Other department", otherCategory, ward);
        resolvedAfter(a, 60, true);
        resolvedAfter(b, 180, false);
        resolvedAfter(c, 120, true);
        resolvedAfter(other, 600, false);

        mvc.perform(get("/api/v1/reports/sla-compliance").param("groupBy", "WARD").with(user(principal(head))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))           // the other department isn't in a head's report
                .andExpect(jsonPath("$[?(@.name == 'Ward No. %d')].met".formatted(ward.getWardNo())).value(2))
                .andExpect(jsonPath("$[?(@.name == 'Ward No. %d')].percent".formatted(ward.getWardNo())).value(100.0))
                .andExpect(jsonPath("$[?(@.name == 'Ward No. %d')].percent".formatted(otherWard.getWardNo()))
                        .value(0.0));
        mvc.perform(get("/api/v1/reports/resolution-time").with(user(principal(head))))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].resolved").value(3))
                .andExpect(jsonPath("$[0].averageHours").value(2.0));          // (1 + 3 + 2) / 3 hours
        mvc.perform(get("/api/v1/reports/sla-compliance").with(user(principal(admin))))
                .andExpect(jsonPath("$[?(@.name == '%s')].total".formatted(otherDepartment.getName())).value(1));
        mvc.perform(get("/api/v1/reports/categories").with(user(principal(head))))
                .andExpect(jsonPath("$[0].name").value(category.getName()))
                .andExpect(jsonPath("$[0].complaints").value(3));
    }

    @Test
    void reportsAreForHeadsAdminsAndTheAuditorOnly() throws Exception {
        mvc.perform(get("/api/v1/reports/sla-compliance").with(user(principal(officer))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reports/complaints.csv").with(user(principal(staff))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reports/sla-compliance").with(user(principal(createUser(Role.AUDITOR)))))
                .andExpect(status().isOk());
        // A head can't ask for another department's report
        mvc.perform(get("/api/v1/reports/monthly.pdf").param("departmentId", otherDepartment.getId().toString())
                .with(user(principal(head)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reports/sla-compliance").param("from", "2026-05-02").param("to", "2026-05-01")
                .with(user(principal(head)))).andExpect(status().isBadRequest());
    }

    @Test
    void theMonthlyPdfHasTheTotalsAndTables() throws Exception {
        long a = file("One");
        resolvedAfter(a, 60, true);
        file("Two");
        YearMonth month = YearMonth.now(NEPAL);

        byte[] pdf = mvc.perform(get("/api/v1/reports/monthly.pdf").param("month", month.toString())
                        .with(user(principal(head))))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"gunasotrack-report-" + month + ".pdf\""))
                .andReturn().getResponse().getContentAsByteArray();

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Monthly report").contains(department.getName())
                    .contains("Complaints received 2").contains("Complaints resolved 1")
                    .contains("Fixed on time 100.0%")
                    .contains(category.getName().substring(0, 39) + "...");   // long names are shortened
        }
    }

    @Test
    void theCsvUsesTheListFiltersAndCannotRunFormulas() throws Exception {
        long risky = file("=HYPERLINK(\"http://evil.example\",\"Click\")");
        long plain = file("Plain \"quoted\" title");
        long other = file("Other department", otherCategory, ward);

        String csv = mvc.perform(get("/api/v1/reports/complaints.csv").with(user(principal(head))))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv; charset=UTF-8"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(csv).startsWith("\uFEFF\"Ticket\",\"Title\"");
        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://evil.example\"\",\"\"Click\"\")\"")
                .contains("\"Plain \"\"quoted\"\" title\"")
                .contains(ticket(risky)).contains(ticket(plain))
                .doesNotContain(ticket(other))
                .doesNotContain(citizen.getEmail());

        String filtered = mvc.perform(get("/api/v1/reports/complaints.csv").param("q", "plain")
                        .with(user(principal(head))))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(filtered.lines()).hasSize(2);
    }
}
