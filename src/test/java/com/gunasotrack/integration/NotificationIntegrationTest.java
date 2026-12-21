package com.gunasotrack.integration;

import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.complaint.escalation.SlaScheduler;
import com.gunasotrack.notification.ComplaintNotifications;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * In-app notifications (Phase 7): who gets what, the wording citizens see, the API, the auto-close reminder, and
 * that a change which is rolled back leaves no notification. Email is covered in NotificationMailIntegrationTest.
 */
class NotificationIntegrationTest extends IntegrationTest {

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
    private ComplaintRepository complaints;
    @Autowired
    private ComplaintNotifications notifications;
    @Autowired
    private SlaScheduler scheduler;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private JdbcTemplate jdbc;

    private Ward ward;
    private Department department;
    private Category category;
    private User citizen;
    private User officer;
    private User staff;
    private User head;

    @BeforeEach
    void setUp() {
        ward = createWard();
        department = createDepartment();
        citizen = createUser(Role.CITIZEN);
        officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, ward, department));
        staff = createUser(Role.FIELD_STAFF);
        assignments.save(StaffAssignment.fieldStaff(staff, ward, department));
        head = createUser(Role.DEPARTMENT_HEAD);
        assignments.save(StaffAssignment.head(head, department));
        category = categories.save(new Category("Category " + UUID.randomUUID(), department, Priority.HIGH));
        slaRules.save(new SlaRule(category, 1, Priority.HIGH, Duration.ofHours(4), Duration.ofHours(14), false,
                Instant.now(), null, Instant.now()));
    }

    private long file(User reporter) {
        return complaintService.file(new FileComplaintRequest(category.getId(), ward.getId(), "Street light out",
                "The light has been off for a week.", "Main road"), List.of(), null, reporter.getId()).id();
    }

    private ResultActions act(User user, long id, ComplaintAction action, String note, Long assigneeId)
            throws Exception {
        long version = jdbc.queryForObject("select version from complaints where id = ?", Long.class, id);
        String body = """
                {"action":"%s","note":%s,"assigneeId":%s,"version":%d}""".formatted(action,
                note == null ? "null" : "\"" + note + "\"", assigneeId, version);
        return mvc.perform(post("/api/v1/complaints/{id}/transitions", id).with(user(principal(user))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** The messages a user got about a complaint, oldest first, as "TYPE: message". */
    private List<String> messages(User user, long complaintId) {
        return jdbc.queryForList("""
                select concat(type, ': ', message) from notifications where user_id = ? and complaint_id = ?
                 order by id""", String.class, user.getId(), complaintId);
    }

    private String ticket(long id) {
        return jdbc.queryForObject("select ticket_no from complaints where id = ?", String.class, id);
    }

    @Test
    void filingSendsAReceiptAndTellsTheOfficer() {
        long id = file(citizen);
        assertThat(messages(citizen, id)).singleElement().asString()
                .startsWith("COMPLAINT_RECEIVED: We received your complaint " + ticket(id));
        assertThat(messages(officer, id)).singleElement().asString().startsWith("NEW_COMPLAINT: New complaint");
        assertThat(messages(head, id)).isEmpty();
    }

    @Test
    void eachStepTellsTheRightPeopleAndNeverTheOneWhoActed() throws Exception {
        long id = file(citizen);
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId()).andExpect(status().isOk());
        act(staff, id, ComplaintAction.START_WORK, null, null).andExpect(status().isOk());
        act(officer, id, ComplaintAction.PUT_ON_HOLD, "Waiting for a new pole", null).andExpect(status().isOk());
        act(officer, id, ComplaintAction.RESUME, null, null).andExpect(status().isOk());
        act(staff, id, ComplaintAction.REQUEST_RESOLUTION, null, null).andExpect(status().isOk());
        act(officer, id, ComplaintAction.RESOLVE, "New bulb fitted", null).andExpect(status().isOk());
        act(citizen, id, ComplaintAction.REOPEN, "Still dark at night", null).andExpect(status().isOk());

        assertThat(messages(citizen, id)).extracting(m -> m.substring(0, m.indexOf(':'))).containsExactly(
                "COMPLAINT_RECEIVED", "ASSIGNED", "WORK_STARTED", "ON_HOLD", "RESUMED", "RESOLVED");
        assertThat(messages(citizen, id).get(3)).contains("on hold: Waiting for a new pole. The deadline is paused");
        // Citizens are never told staff names.
        assertThat(String.join(" ", messages(citizen, id))).doesNotContain(staff.getFullName())
                .doesNotContain(officer.getFullName());

        assertThat(messages(staff, id)).extracting(m -> m.substring(0, m.indexOf(':')))
                .containsExactly("ASSIGNED", "REOPENED");
        assertThat(messages(officer, id)).extracting(m -> m.substring(0, m.indexOf(':')))
                .containsExactly("NEW_COMPLAINT", "RESOLUTION_REQUESTED", "REOPENED");
        assertThat(messages(officer, id).get(2)).endsWith("reopened " + ticket(id) + ": Still dark at night.");
    }

    @Test
    void aRejectionGivesTheReasonAndAnAppealGoesToTheHead() throws Exception {
        long id = file(citizen);
        act(officer, id, ComplaintAction.REJECT, "Private land, not a public road", null).andExpect(status().isOk());
        assertThat(messages(citizen, id)).last().asString()
                .contains("was rejected: Private land, not a public road. If you disagree, you can appeal once");

        act(citizen, id, ComplaintAction.APPEAL, "It is a public lane", null).andExpect(status().isOk());
        assertThat(messages(head, id)).singleElement().asString().startsWith("APPEALED:");
    }

    @Test
    void commentsGoToTheOtherSideAndInternalNotesToNobody() throws Exception {
        long id = file(citizen);
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId()).andExpect(status().isOk());
        comment(officer, id, "Checked by the team, parts ordered", true);
        comment(officer, id, "We have ordered the parts.", false);
        comment(citizen, id, "Thank you, any date yet?", false);

        assertThat(messages(citizen, id)).filteredOn(m -> m.startsWith("NEW_COMMENT")).singleElement().asString()
                .isEqualTo("NEW_COMMENT: New reply from the municipality on " + ticket(id)
                        + ": We have ordered the parts.");
        assertThat(messages(staff, id)).filteredOn(m -> m.startsWith("NEW_COMMENT")).singleElement().asString()
                .contains("from the citizen").contains("any date yet?");
        assertThat(messages(officer, id)).filteredOn(m -> m.startsWith("NEW_COMMENT")).hasSize(1);
        assertThat(String.join(" ", messages(citizen, id))).doesNotContain("parts ordered");
    }

    private void comment(User user, long id, String body, boolean internal) throws Exception {
        mvc.perform(post("/api/v1/complaints/{id}/comments", id).with(user(principal(user))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"%s\",\"internal\":%s}".formatted(body, internal)))
                .andExpect(status().isCreated());
    }

    @Test
    void theReporterOfAMergedComplaintHearsAboutTheMainOne() throws Exception {
        long main = file(citizen);
        User neighbour = createUser(Role.CITIZEN);
        long duplicate = file(neighbour);
        String body = """
                {"action":"MARK_DUPLICATE","parentTicketNo":"%s","version":0}""".formatted(ticket(main));
        mvc.perform(post("/api/v1/complaints/{id}/transitions", duplicate).with(user(principal(officer)))
                .with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        assertThat(messages(neighbour, duplicate)).last().asString()
                .startsWith("MERGED: " + ticket(duplicate) + " reports the same problem as " + ticket(main));

        act(officer, main, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId()).andExpect(status().isOk());
        assertThat(messages(neighbour, main)).singleElement().asString().startsWith("ASSIGNED:");
        assertThat(messages(citizen, main)).last().asString().startsWith("ASSIGNED:");
    }

    @Test
    void aChangeThatIsRolledBackLeavesNoNotification() {
        long id = file(citizen);
        int before = messages(citizen, id).size();
        transactions.executeWithoutResult(tx -> {
            notifications.transition(complaints.findById(id).orElseThrow(), ComplaintAction.START_WORK, null, null);
            tx.setRollbackOnly();   // as if something after the notification failed
        });
        assertThat(messages(citizen, id)).hasSize(before);
    }

    @Test
    void escalationsTellTheOfficerThenTheHeadAndCitizenThenTheAdmins() throws Exception {
        User admin = createUser(Role.ADMIN);
        long id = file(citizen);
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId()).andExpect(status().isOk());
        int minutes = (14 + 28) * 60;   // the fix is late by twice the fix time
        jdbc.update(portable("""
                update complaints set sla_cycle_started_at = sla_cycle_started_at - interval ? minute,
                       first_response_due_at = first_response_due_at - interval ? minute,
                       resolution_due_at = resolution_due_at - interval ? minute where id = ?"""),
                minutes, minutes, minutes, id);
        scheduler.checkDeadlines();

        assertThat(messages(officer, id)).filteredOn(m -> m.startsWith("ESCALATED")).hasSize(1);
        assertThat(messages(staff, id)).filteredOn(m -> m.startsWith("ESCALATED")).hasSize(1);
        assertThat(messages(head, id)).filteredOn(m -> m.startsWith("ESCALATED")).singleElement().asString()
                .contains("escalated to you");
        assertThat(messages(citizen, id)).filteredOn(m -> m.startsWith("ESCALATED")).singleElement().asString()
                .contains("escalated to the head of " + department.getName());
        assertThat(messages(admin, id)).singleElement().asString().contains("critically overdue");
    }

    @Test
    void oneReminderTheDayBeforeAutoClose() throws Exception {
        long soon = file(citizen);
        long later = file(citizen);
        for (long id : List.of(soon, later)) {
            act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId()).andExpect(status().isOk());
            act(staff, id, ComplaintAction.START_WORK, null, null).andExpect(status().isOk());
            act(officer, id, ComplaintAction.RESOLVE, "Fixed", null).andExpect(status().isOk());
        }
        jdbc.update(portable("update complaints set resolved_at = resolved_at - interval 150 hour where id = ?"), soon);
        jdbc.update(portable("update complaints set resolved_at = resolved_at - interval 3 day where id = ?"), later);

        scheduler.remindBeforeAutoClose();
        scheduler.remindBeforeAutoClose();

        assertThat(messages(citizen, soon)).filteredOn(m -> m.startsWith("AUTO_CLOSE_REMINDER")).singleElement()
                .asString().contains("will be closed automatically on");
        assertThat(messages(citizen, later)).noneMatch(m -> m.startsWith("AUTO_CLOSE_REMINDER"));
    }

    // ------------------------------------------------------------------ API

    @Test
    void theApiListsOnlyYourOwnAndMarksThemRead() throws Exception {
        long id = file(citizen);
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId()).andExpect(status().isOk());

        mvc.perform(get("/api/v1/notifications").with(user(principal(citizen))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].type").value("ASSIGNED"))
                .andExpect(jsonPath("$.content[0].read").value(false))
                .andExpect(jsonPath("$.content[0].link").value("/complaints/" + id))
                .andExpect(jsonPath("$.content[0].ticketNo").value(ticket(id)));
        mvc.perform(get("/api/v1/notifications/unread-count").with(user(principal(citizen))))
                .andExpect(jsonPath("$.count").value(2));

        Long first = jdbc.queryForObject("select min(id) from notifications where user_id = ?", Long.class,
                citizen.getId());
        // Someone else's notification: 404, as if it didn't exist.
        mvc.perform(post("/api/v1/notifications/{id}/read", first).with(user(principal(officer))).with(csrf()))
                .andExpect(status().isNotFound());
        for (int i = 0; i < 2; i++) {   // the same request twice is fine
            mvc.perform(post("/api/v1/notifications/{id}/read", first).with(user(principal(citizen))).with(csrf()))
                    .andExpect(status().isNoContent());
        }
        mvc.perform(get("/api/v1/notifications?unreadOnly=true").with(user(principal(citizen))))
                .andExpect(jsonPath("$.totalElements").value(1));

        mvc.perform(post("/api/v1/notifications/read-all").with(user(principal(citizen))).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/notifications/unread-count").with(user(principal(citizen))))
                .andExpect(jsonPath("$.count").value(0));
        // The officer's own are untouched.
        mvc.perform(get("/api/v1/notifications/unread-count").with(user(principal(officer))))
                .andExpect(jsonPath("$.count").value(1));
    }

    @Test
    void theApiNeedsSignInAndAToken() throws Exception {
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/notifications/read-all").with(user(principal(citizen))))
                .andExpect(status().isForbidden());
    }

    @Test
    void thePageHasTheBell() throws Exception {
        mvc.perform(get("/notifications").with(user(principal(citizen))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"bellCount\"")))
                .andExpect(content().string(containsString("/js/pages/notifications.js")));
        mvc.perform(get("/")).andExpect(content().string(not(containsString("bellCount"))));
    }
}
