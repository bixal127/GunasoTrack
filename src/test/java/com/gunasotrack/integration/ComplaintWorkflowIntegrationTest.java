package com.gunasotrack.integration;

import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.api.WorkflowDtos.TransitionRequest;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.complaint.history.ComplaintHistoryRepository;
import com.gunasotrack.complaint.workflow.TransitionService;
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
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.gunasotrack.complaint.domain.ComplaintAction.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The complaint lifecycle through the API: transitions, record-level access, history and comments. */
class ComplaintWorkflowIntegrationTest extends IntegrationTest {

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
    private TransitionService transitionService;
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
    void setUpADepartmentWithItsPeople() {
        ward = createWard();
        department = createDepartment();
        category = newCategory();
        citizen = createUser(Role.CITIZEN);
        officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, ward, department));
        staff = createUser(Role.FIELD_STAFF);
        assignments.save(StaffAssignment.fieldStaff(staff, ward, department));
        head = createUser(Role.DEPARTMENT_HEAD);
        assignments.save(StaffAssignment.head(head, department));
    }

    // ------------------------------------------------------------------ helpers

    private Category newCategory() {
        Category c = categories.save(new Category("Category " + UUID.randomUUID(), department, Priority.HIGH));
        // A 24/7 rule, so that time arithmetic in these tests doesn't depend on when they run (office hours are
        // tested in SlaIntegrationTest and the unit tests).
        slaRules.save(new SlaRule(c, 1, Priority.HIGH, Duration.ofHours(4), Duration.ofHours(14), false,
                Instant.now(), null, Instant.now()));
        return c;
    }

    private long fileOne(Category c) {
        FileComplaintRequest request = new FileComplaintRequest(c.getId(), ward.getId(), "Pipe burst on the road",
                "Water has been leaking for two days.", "Near the school gate");
        return complaintService.file(request, List.of(), null, citizen.getId()).id();
    }

    private long fileOne() {
        return fileOne(category);
    }

    private long version(long id) {
        return jdbc.queryForObject("select version from complaints where id = ?", Long.class, id);
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("select * from complaints where id = ?", id);
    }

    private ResultActions act(User user, long id, ComplaintAction action, String note, Long assigneeId,
                              String parentTicketNo) throws Exception {
        String body = """
                {"action":"%s","note":%s,"assigneeId":%s,"parentTicketNo":%s,"version":%d}""".formatted(action,
                note == null ? "null" : "\"" + note + "\"", assigneeId, parentTicketNo == null ? "null"
                        : "\"" + parentTicketNo + "\"", version(id));
        return mvc.perform(post("/api/v1/complaints/{id}/transitions", id).with(user(principal(user))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions act(User user, long id, ComplaintAction action, String note) throws Exception {
        return act(user, id, action, note, null, null);
    }

    private void bringToInProgress(long id) throws Exception {
        act(officer, id, ACCEPT_AND_ASSIGN, null, staff.getId(), null).andExpect(status().isOk());
        act(staff, id, START_WORK, null).andExpect(status().isOk());
    }

    private void bringToResolved(long id) throws Exception {
        bringToInProgress(id);
        act(officer, id, RESOLVE, "Pipe replaced").andExpect(status().isOk());
    }

    private List<Map<String, Object>> history(long id) {
        return jdbc.queryForList("select * from complaint_history where complaint_id = ? order by created_at, id", id);
    }

    private String ticketOf(long id) {
        return (String) row(id).get("ticket_no");
    }

    // ------------------------------------------------------------------ the lifecycle

    @Test
    void aComplaintGoesFromFiledToClosedWithAHistoryRowForEveryStep() throws Exception {
        long id = fileOne();

        act(officer, id, ACCEPT_AND_ASSIGN, null, staff.getId(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.staff.assignedStaffName").value(staff.getFullName()));
        act(staff, id, START_WORK, null).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        act(staff, id, REQUEST_RESOLUTION, "Done, please check").andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        act(officer, id, RESOLVE, "Pipe replaced").andExpect(jsonPath("$.status").value("RESOLVED"));
        act(citizen, id, CONFIRM, "Thank you").andExpect(jsonPath("$.status").value("CLOSED"));

        Map<String, Object> c = row(id);
        assertThat(c.get("status")).isEqualTo("CLOSED");
        assertThat(c.get("sla_status")).isEqualTo("MET");
        assertThat(c.get("first_responded_at")).isNotNull();
        assertThat(c.get("resolution_requested_at")).isNotNull();
        assertThat(c.get("resolved_at")).isNotNull();
        assertThat(c.get("closed_at")).isNotNull();

        List<Map<String, Object>> steps = history(id);
        assertThat(steps).extracting(h -> h.get("action")).containsExactly("FILE", "ACCEPT_AND_ASSIGN", "START_WORK",
                "REQUEST_RESOLUTION", "RESOLVE", "CONFIRM");
        assertThat(steps).extracting(h -> h.get("to_status")).containsExactly("NEW", "ASSIGNED", "IN_PROGRESS",
                "IN_PROGRESS", "RESOLVED", "CLOSED");
        assertThat(steps.get(1).get("from_status")).isEqualTo("NEW");
        assertThat(((Number) steps.get(4).get("actor_id")).longValue()).isEqualTo(officer.getId());
        assertThat(steps.get(4).get("note")).isEqualTo("Pipe replaced");
        assertThat((String) steps.get(1).get("details")).contains(staff.getFullName());
    }

    @Test
    void citizensSeeTheTimelineWithoutStaffNamesOrDetails() throws Exception {
        long id = fileOne();
        bringToInProgress(id);

        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.timeline[0].by").value("You"))
                .andExpect(jsonPath("$.timeline[1].by").value("Municipality staff"))
                .andExpect(jsonPath("$.timeline[1].details").value(nullValue()))
                .andExpect(content().string(not(containsString(staff.getFullName()))));
        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(officer))))
                .andExpect(jsonPath("$.timeline[1].by").value(officer.getFullName()))
                .andExpect(jsonPath("$.timeline[1].details").value("Assigned to " + staff.getFullName() + "."));
        mvc.perform(get("/api/v1/complaints/{id}/history", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[2].by").value("Municipality staff"));
        mvc.perform(get("/api/v1/complaints/{id}/history", id).with(user(principal(createUser(Role.CITIZEN)))))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ 404 / 403 / 409 (design D1)

    @Test
    void someoneWhoMayNotSeeTheComplaintIsToldItWasNotFound() throws Exception {
        long id = fileOne();
        User otherOfficer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(otherOfficer, createWard(), department));
        User otherCitizen = createUser(Role.CITIZEN);

        act(otherOfficer, id, ACCEPT_AND_ASSIGN, null, staff.getId(), null).andExpect(status().isNotFound());
        act(otherCitizen, id, REJECT, "no").andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/complaints/{id}/allowed-actions", id).with(user(principal(otherOfficer))))
                .andExpect(status().isNotFound());
        assertThat(row(id).get("status")).isEqualTo("NEW");
    }

    @Test
    void someoneWhoMaySeeButNotActIsForbidden() throws Exception {
        long id = fileOne();
        act(citizen, id, ACCEPT_AND_ASSIGN, null, staff.getId(), null).andExpect(status().isForbidden());
        // The auditor sees everything but takes no part.
        act(createUser(Role.AUDITOR), id, REJECT, "Not ours").andExpect(status().isForbidden());
        act(createUser(Role.ADMIN), id, REJECT, "Not ours").andExpect(status().isForbidden());
        // The system's own actions are never available to people.
        act(officer, id, AUTO_CLOSE, null).andExpect(status().isForbidden());
    }

    @Test
    void aMoveTheStatusDoesNotAllowIsAConflictAndChangesNothing() throws Exception {
        long id = fileOne();
        act(officer, id, RESOLVE, "Fixed")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Transition NEW → RESOLVED is not allowed."));
        assertThat(row(id).get("status")).isEqualTo("NEW");
        assertThat(history(id)).hasSize(1);
    }

    @Test
    void aStaleVersionIsAConflict() throws Exception {
        long id = fileOne();
        long seen = version(id);
        act(officer, id, ACCEPT_AND_ASSIGN, null, staff.getId(), null).andExpect(status().isOk());

        // The head acts on the page they loaded before the officer's change.
        String body = """
                {"action":"REJECT","note":"Not a municipal matter","version":%d}""".formatted(seen);
        mvc.perform(post("/api/v1/complaints/{id}/transitions", id).with(user(principal(head))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("Someone else changed this complaint")));
    }

    @Test
    void ofManySimultaneousChangesOnlyOneWins() throws Exception {
        long id = fileOne();
        long seen = version(id);
        int people = 6;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(people)) {
            for (int i = 0; i < people; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        transitionService.apply(id, new TransitionRequest(ACCEPT_AND_ASSIGN, null, staff.getId(),
                                null, seen), principal(officer));
                        return true;
                    } catch (ConflictException | OptimisticLockingFailureException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int winners = 0;
            for (Future<Boolean> result : results) {
                winners += result.get() ? 1 : 0;
            }
            assertThat(winners).isEqualTo(1);
        }
        assertThat(history(id)).hasSize(2);
    }

    // ------------------------------------------------------------------ guards that need the database

    @Test
    void theAssigneeMustBeFieldStaffOfThisWardAndDepartment() throws Exception {
        long id = fileOne();
        User staffElsewhere = createUser(Role.FIELD_STAFF);
        assignments.save(StaffAssignment.fieldStaff(staffElsewhere, createWard(), department));

        act(officer, id, ACCEPT_AND_ASSIGN, null, null, null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("Choose who will do the work."));
        act(officer, id, ACCEPT_AND_ASSIGN, null, staffElsewhere.getId(), null).andExpect(status().isBadRequest());
        act(officer, id, ACCEPT_AND_ASSIGN, null, head.getId(), null).andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/complaints/{id}/allowed-actions", id).with(user(principal(officer))))
                .andExpect(jsonPath("$.actions[*].action").value(hasItem("ACCEPT_AND_ASSIGN")))
                .andExpect(jsonPath("$.assignees.length()").value(1))
                .andExpect(jsonPath("$.assignees[0].id").value(staff.getId()));
    }

    @Test
    void reasonsAreRequired() throws Exception {
        long id = fileOne();
        act(officer, id, REJECT, " ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Give a reason."));
    }

    @Test
    void timeOnHoldMovesTheResolutionDeadline() throws Exception {
        long id = fileOne();
        bringToInProgress(id);
        act(officer, id, PUT_ON_HOLD, "Waiting for a new pipe").andExpect(jsonPath("$.status").value("ON_HOLD"));
        LocalDateTime dueBefore = (LocalDateTime) row(id).get("resolution_due_at");
        // As if it had been on hold for two hours.
        jdbc.update("update complaints set paused_at = paused_at - interval 2 hour where id = ?", id);

        act(officer, id, RESUME, null).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        Map<String, Object> c = row(id);
        assertThat(Duration.between(dueBefore, (LocalDateTime) c.get("resolution_due_at")).toMinutes())
                .isBetween(119L, 121L);
        assertThat(((Number) c.get("paused_total_minutes")).intValue()).isBetween(119, 121);
        assertThat(c.get("paused_at")).isNull();
    }

    @Test
    void theFirstReopenGoesBackToTheOfficerTheSecondToTheHeadAndThereIsNoThird() throws Exception {
        long id = fileOne();
        bringToResolved(id);
        // As if filed yesterday, so the new cycle's start is clearly different.
        jdbc.update("update complaints set sla_cycle_started_at = sla_cycle_started_at - interval 1 day where id = ?", id);
        LocalDateTime firstCycle = (LocalDateTime) row(id).get("sla_cycle_started_at");

        act(citizen, id, REOPEN, "Still leaking").andExpect(jsonPath("$.status").value("REOPENED"));
        Map<String, Object> c = row(id);
        assertThat(((Number) c.get("assigned_officer_id")).longValue()).isEqualTo(officer.getId());
        assertThat((LocalDateTime) c.get("sla_cycle_started_at")).isAfter(firstCycle.plusHours(23));
        assertThat(c.get("sla_status")).isEqualTo("ON_TRACK");
        assertThat(c.get("resolved_at")).isNull();

        act(officer, id, ACCEPT_AND_ASSIGN, null, staff.getId(), null).andExpect(status().isOk());
        act(staff, id, START_WORK, null).andExpect(status().isOk());
        act(officer, id, RESOLVE, "Fixed again").andExpect(status().isOk());
        act(citizen, id, REOPEN, "Still leaking").andExpect(status().isOk());
        assertThat(((Number) row(id).get("assigned_officer_id")).longValue()).isEqualTo(head.getId());
        assertThat(((Number) row(id).get("reopen_count")).intValue()).isEqualTo(2);

        act(head, id, ACCEPT_AND_ASSIGN, null, staff.getId(), null).andExpect(status().isOk());
        act(staff, id, START_WORK, null).andExpect(status().isOk());
        act(head, id, RESOLVE, "Whole pipe replaced").andExpect(status().isOk());
        act(citizen, id, REOPEN, "Still leaking").andExpect(status().isConflict());
        act(citizen, id, CONFIRM, null).andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    void aRejectionCanBeAppealedOnceToTheDepartmentHead() throws Exception {
        long id = fileOne();
        act(officer, id, REJECT, "This is a private pipe").andExpect(jsonPath("$.status").value("REJECTED"));
        act(citizen, id, APPEAL, "It is the public main").andExpect(jsonPath("$.status").value("NEW"));
        Map<String, Object> c = row(id);
        assertThat(((Number) c.get("assigned_officer_id")).longValue()).isEqualTo(head.getId());
        assertThat(c.get("appealed")).isIn(true, 1, (byte) 1);
        assertThat(c.get("first_responded_at")).isNull();

        act(head, id, REJECT, "Checked: private").andExpect(status().isOk());
        act(citizen, id, APPEAL, "Please look again").andExpect(status().isConflict());
    }

    @Test
    void mergedComplaintsCloseWithTheirMainComplaint() throws Exception {
        long main = fileOne();
        long duplicate = fileOne();

        act(officer, duplicate, MARK_DUPLICATE, null, null, ticketOf(duplicate)).andExpect(status().isBadRequest());
        act(officer, duplicate, MARK_DUPLICATE, null, null, "GRV-1999-000001").andExpect(status().isNotFound());
        act(officer, duplicate, MARK_DUPLICATE, "Same burst pipe", null, ticketOf(main).toLowerCase())
                .andExpect(jsonPath("$.status").value("MERGED"))
                .andExpect(jsonPath("$.parentTicketNo").value(ticketOf(main)));

        bringToResolved(main);
        act(citizen, main, CONFIRM, null).andExpect(status().isOk());

        assertThat(row(duplicate).get("status")).isEqualTo("CLOSED");
        Map<String, Object> last = history(duplicate).getLast();
        assertThat(last.get("action")).isEqualTo("PARENT_CLOSED");
        assertThat(last.get("actor_id")).isNull();
        assertThat(last.get("note")).isEqualTo("Closed together with " + ticketOf(main) + ".");
    }

    @Test
    void aDuplicateMustBeOfTheSameCategoryAndTheMainComplaintStillOpen() throws Exception {
        long other = fileOne(newCategory());
        long duplicate = fileOne();
        act(officer, duplicate, MARK_DUPLICATE, null, null, ticketOf(other))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("same category")));

        long rejected = fileOne();
        act(officer, rejected, REJECT, "Not ours").andExpect(status().isOk());
        act(officer, duplicate, MARK_DUPLICATE, null, null, ticketOf(rejected))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("still open")));
    }

    @Test
    void theAllowedActionsFollowTheRoleAndStatus() throws Exception {
        long id = fileOne();
        mvc.perform(get("/api/v1/complaints/{id}/allowed-actions", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.actions.length()").value(0))
                .andExpect(jsonPath("$.version").value(version(id)));
        mvc.perform(get("/api/v1/complaints/{id}/allowed-actions", id).with(user(principal(officer))))
                .andExpect(jsonPath("$.actions[*].action")
                        .value(contains("ACCEPT_AND_ASSIGN", "REJECT", "MARK_DUPLICATE")))
                .andExpect(jsonPath("$.actions[1].note").value("REQUIRED"));
        bringToResolved(id);
        mvc.perform(get("/api/v1/complaints/{id}/allowed-actions", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.actions[*].action").value(contains("CONFIRM", "REOPEN")));
    }

    // ------------------------------------------------------------------ history and comments

    @Test
    void historyCanOnlyBeAddedToAndRead() {
        List<String> methods = Arrays.stream(ComplaintHistoryRepository.class.getDeclaredMethods())
                .map(Method::getName).toList();
        assertThat(methods).containsExactlyInAnyOrder("save", "findByComplaintIdOrderByCreatedAtAscIdAsc",
                "existsByComplaintIdAndAction");   // reads only: nothing can change or delete a history row
        assertThat(ComplaintHistoryRepository.class.getInterfaces()[0].getSimpleName()).isEqualTo("Repository");
    }

    @Test
    void internalNotesAreHiddenFromTheCitizen() throws Exception {
        long id = fileOne();
        comment(citizen, id, "It is getting worse", false).andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorName").value("You"));
        comment(officer, id, "Contractor booked for Monday", true).andExpect(status().isCreated());
        comment(officer, id, "We will fix it on Monday", false).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/complaints/{id}/comments", id).with(user(principal(citizen))))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].authorName").value("Municipality staff"))
                .andExpect(content().string(not(containsString("Contractor"))));
        mvc.perform(get("/api/v1/complaints/{id}/comments", id).with(user(principal(officer))))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].authorName").value(citizen.getFullName()))
                .andExpect(jsonPath("$[1].internal").value(true));
        // Nothing of comments reaches the public tracking page.
        mvc.perform(get("/api/v1/public/track/{t}", ticketOf(id)))
                .andExpect(content().string(not(containsString("Monday"))));
    }

    @Test
    void aCommentMayLeaveOutTheInternalFlag() throws Exception {
        // Exactly what the citizen's form sends: it has no "internal note" checkbox.
        long id = fileOne();
        mvc.perform(post("/api/v1/complaints/{id}/comments", id).with(user(principal(citizen))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"It is getting worse\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.internal").value(false));
    }

    @Test
    void onlyPeopleTakingPartMayComment() throws Exception {
        long id = fileOne();
        comment(citizen, id, "Internal?", true).andExpect(status().isForbidden());
        User auditor = createUser(Role.AUDITOR);
        comment(auditor, id, "Looks slow", false).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/complaints/{id}/comments", id).with(user(principal(auditor))))
                .andExpect(status().isOk());
        comment(createUser(Role.CITIZEN), id, "Me too", false).andExpect(status().isNotFound());
        comment(citizen, id, " ", false).andExpect(status().isBadRequest());
    }

    private ResultActions comment(User user, long id, String body, boolean internal) throws Exception {
        return mvc.perform(post("/api/v1/complaints/{id}/comments", id).with(user(principal(user))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"%s\",\"internal\":%s}".formatted(body, internal)));
    }
}
