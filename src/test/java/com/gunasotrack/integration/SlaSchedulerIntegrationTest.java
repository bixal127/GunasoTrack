package com.gunasotrack.integration;

import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.complaint.escalation.EscalationService.Outcome;
import com.gunasotrack.complaint.escalation.SlaScheduler;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
import com.gunasotrack.sla.SlaStatus;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The background jobs against the real database (Phase 6): escalation levels, never twice even when runs overlap,
 * the stored SLA status, and auto-close. The jobs are switched off in tests and called directly. Rules are 24/7 and
 * stored times are moved back, so the tests pass at any time of day.
 */
class SlaSchedulerIntegrationTest extends IntegrationTest {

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
    private SlaScheduler scheduler;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TransactionTemplate transactions;

    private Ward ward;
    private Department department;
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
    }

    /** First response in 4 hours, fix in 14, counted around the clock. */
    private long file() {
        Category category = categories.save(new Category("Category " + UUID.randomUUID(), department, Priority.HIGH));
        slaRules.save(new SlaRule(category, 1, Priority.HIGH, Duration.ofHours(4), Duration.ofHours(14), false,
                Instant.now(), null, Instant.now()));
        return complaintService.file(new FileComplaintRequest(category.getId(), ward.getId(), "Street light out",
                "The light has been off for a week.", "Main road"), List.of(), null, citizen.getId()).id();
    }

    /** As if the SLA cycle and both deadlines had started this many minutes earlier. */
    private void startedMinutesAgo(long id, int minutes) {
        jdbc.update(portable("""
                update complaints set sla_cycle_started_at = sla_cycle_started_at - interval ? minute,
                       first_response_due_at = first_response_due_at - interval ? minute,
                       resolution_due_at = resolution_due_at - interval ? minute
                 where id = ?"""), minutes, minutes, minutes, id);
    }

    private ResultActions act(User user, long id, ComplaintAction action, Long assigneeId) throws Exception {
        long version = version(id);
        String body = """
                {"action":"%s","note":"Done for the test","assigneeId":%s,"version":%d}""".formatted(action,
                assigneeId, version);
        return mvc.perform(post("/api/v1/complaints/{id}/transitions", id).with(user(principal(user))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long version(long id) {
        return jdbc.queryForObject("select version from complaints where id = ?", Long.class, id);
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("select * from complaints where id = ?", id);
    }

    private List<Map<String, Object>> escalations(long id) {
        return jdbc.queryForList("select level, escalated_to_id, reason from escalations where complaint_id = ?"
                + " order by level", id);
    }

    private int escalationHistoryRows(long id) {
        return jdbc.queryForObject("select count(*) from complaint_history where complaint_id = ? and action = ?",
                Integer.class, id, ComplaintAction.ESCALATE.name());
    }

    @Test
    void onTrackComplaintsAreLeftAlone() {
        long id = file();
        scheduler.checkDeadlines();
        assertThat(row(id).get("escalation_level")).isEqualTo(0);
        assertThat(escalations(id)).isEmpty();
    }

    @Test
    void atRiskIsLevelOneAndGoesToTheOfficer() {
        long id = file();
        long before = version(id);
        startedMinutesAgo(id, 190);   // 79% of the 4-hour first response
        scheduler.checkDeadlines();

        Map<String, Object> c = row(id);
        assertThat(c.get("escalation_level")).isEqualTo(1);
        assertThat(c.get("sla_status")).isEqualTo("AT_RISK");
        assertThat(version(id)).isEqualTo(before + 1);
        List<Map<String, Object>> rows = escalations(id);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().get("escalated_to_id")).isEqualTo(officer.getId());
        assertThat((String) rows.getFirst().get("reason")).contains("first response");
        assertThat(escalationHistoryRows(id)).isEqualTo(1);
    }

    @Test
    void runningAgainChangesNothing() {
        long id = file();
        startedMinutesAgo(id, 300);   // overdue
        assertThat(scheduler.checkDeadlines()).containsEntry(Outcome.ESCALATED, 1);
        long version = version(id);

        Map<Outcome, Integer> again = scheduler.checkDeadlines();
        assertThat(again).doesNotContainKey(Outcome.ESCALATED);
        assertThat(escalations(id)).hasSize(2);
        assertThat(escalationHistoryRows(id)).isEqualTo(2);
        assertThat(version(id)).isEqualTo(version);
    }

    @Test
    void overdueSkippingAtRiskRecordsBothLevelsAndGoesToTheHead() {
        long id = file();
        startedMinutesAgo(id, 300);   // first response 1 hour late; nobody ran the job at 75%
        scheduler.checkDeadlines();

        assertThat(row(id).get("escalation_level")).isEqualTo(2);
        assertThat(row(id).get("sla_status")).isEqualTo("BREACHED");
        assertThat(escalations(id)).extracting(r -> r.get("level")).containsExactly(1, 2);
        assertThat(escalations(id).get(1).get("escalated_to_id")).isEqualTo(head.getId());
        // The level is not reset by later steps: a late first response is not critical, however late (D7).
        startedMinutesAgo(id, 10_000);
        scheduler.checkDeadlines();
        assertThat(row(id).get("escalation_level")).isEqualTo(2);
    }

    @Test
    void aFixLateByTwiceTheFixTimeIsCritical() throws Exception {
        long id = file();
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, staff.getId()).andExpect(status().isOk());
        startedMinutesAgo(id, (14 + 28) * 60);   // fix due 14 h after the start, now 28 h past it
        scheduler.checkDeadlines();

        assertThat(row(id).get("escalation_level")).isEqualTo(3);
        assertThat(escalations(id)).extracting(r -> r.get("level")).containsExactly(1, 2, 3);
        assertThat(escalations(id).get(2).get("escalated_to_id")).isNull();
        assertThat((String) escalations(id).get(2).get("reason")).startsWith("Critical");
    }

    @Test
    void theCitizenSeesTheEscalationWithoutNames() throws Exception {
        long id = file();
        startedMinutesAgo(id, 300);
        scheduler.checkDeadlines();

        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(citizen))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.escalationLevel").value(2))
                .andExpect(jsonPath("$.timeline[?(@.actionLabel == 'Escalated')]").isNotEmpty())
                .andExpect(jsonPath("$.timeline[?(@.by == '%s')]".formatted(head.getFullName())).isEmpty());
    }

    @Test
    void twoRunsAtOnceEscalateOnlyOnce() throws Exception {
        List<Long> ids = List.of(file(), file(), file());
        for (Long id : ids) {
            startedMinutesAgo(id, 300);
        }
        int runs = 4;
        CountDownLatch start = new CountDownLatch(1);
        Callable<Map<Outcome, Integer>> run = () -> {
            start.await();
            return scheduler.checkDeadlines();
        };
        try (ExecutorService pool = Executors.newFixedThreadPool(runs)) {
            List<Future<Map<Outcome, Integer>>> results = new java.util.ArrayList<>();
            for (int i = 0; i < runs; i++) {
                results.add(pool.submit(run));
            }
            start.countDown();
            for (Future<Map<Outcome, Integer>> result : results) {
                result.get();   // a run never throws: failures are logged and retried next time
            }
        }
        for (Long id : ids) {
            assertThat(row(id).get("escalation_level")).isEqualTo(2);
            assertThat(escalations(id)).extracting(r -> r.get("level")).containsExactly(1, 2);
            assertThat(escalationHistoryRows(id)).isEqualTo(2);
        }
    }

    @Test
    void theConditionalUpdateRefusesAStaleVersionOrALowerLevel() {
        long id = file();
        long version = version(id);
        assertThat(raise(id, version - 1, 1)).isZero();   // someone changed it since it was read
        assertThat(raise(id, version, 0)).isZero();       // not higher than the current level
        assertThat(raise(id, version, 2)).isOne();
        assertThat(raise(id, version + 1, 1)).isZero();   // never lower
    }

    private int raise(long id, long version, int level) {
        return transactions.execute(tx -> complaints.raiseEscalationLevel(id, version, level, SlaStatus.BREACHED));
    }

    @Test
    void theDatabaseRefusesASecondRowForTheSameLevel() {
        long id = file();
        String insert = "insert into escalations (complaint_id, level, reason, created_at) values (?, 1, 'x', ?)";
        jdbc.update(insert, id, java.sql.Timestamp.from(Instant.now()));
        assertThatThrownBy(() -> jdbc.update(insert, id, java.sql.Timestamp.from(Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aStaffPageOpenBeforeTheEscalationGetsAConflict() throws Exception {
        long id = file();
        long seen = version(id);
        startedMinutesAgo(id, 200);
        scheduler.checkDeadlines();
        String body = """
                {"action":"ACCEPT_AND_ASSIGN","assigneeId":%d,"version":%d}""".formatted(staff.getId(), seen);
        mvc.perform(post("/api/v1/complaints/{id}/transitions", id).with(user(principal(officer))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void theStoredStatusIsKeptCurrentWithoutTouchingTheVersion() throws Exception {
        long id = file();
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, staff.getId()).andExpect(status().isOk());
        startedMinutesAgo(id, 200);   // first response done; the fix is at 24%
        jdbc.update("update complaints set sla_status = 'AT_RISK' where id = ?", id);   // an old reading
        long version = version(id);

        assertThat(scheduler.checkDeadlines()).containsEntry(Outcome.STATUS_REFRESHED, 1);
        assertThat(row(id).get("sla_status")).isEqualTo("ON_TRACK");
        assertThat(version(id)).isEqualTo(version);
    }

    @Test
    void onHoldNothingIsEscalated() throws Exception {
        long id = file();
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, staff.getId()).andExpect(status().isOk());
        act(staff, id, ComplaintAction.START_WORK, null).andExpect(status().isOk());
        act(officer, id, ComplaintAction.PUT_ON_HOLD, null).andExpect(status().isOk());
        // On hold since 3 days, so the hold covers the time that would otherwise be late.
        jdbc.update(portable("update complaints set paused_at = paused_at - interval 3 day where id = ?"), id);
        startedMinutesAgo(id, 60);
        scheduler.checkDeadlines();
        assertThat(row(id).get("escalation_level")).isEqualTo(0);
    }

    // ------------------------------------------------------------------ auto-close

    private long resolvedDaysAgo(int days) throws Exception {
        long id = file();
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, staff.getId()).andExpect(status().isOk());
        act(staff, id, ComplaintAction.START_WORK, null).andExpect(status().isOk());
        act(officer, id, ComplaintAction.RESOLVE, null).andExpect(status().isOk());
        jdbc.update(portable("update complaints set resolved_at = resolved_at - interval ? day where id = ?"), days, id);
        return id;
    }

    @Test
    void aResolvedComplaintIsClosedAfterSevenDaysWithoutAReply() throws Exception {
        long old = resolvedDaysAgo(8);
        long recent = resolvedDaysAgo(6);

        assertThat(scheduler.closeResolved()).isGreaterThanOrEqualTo(1);
        assertThat(row(old).get("status")).isEqualTo("CLOSED");
        assertThat(row(old).get("closed_at")).isNotNull();
        assertThat(row(recent).get("status")).isEqualTo("RESOLVED");
        assertThat(jdbc.queryForObject("""
                select note from complaint_history where complaint_id = ? and action = 'AUTO_CLOSE'""",
                String.class, old)).contains("7 days");

        // A second run finds nothing more to do.
        scheduler.closeResolved();
        assertThat(jdbc.queryForObject("""
                select count(*) from complaint_history where complaint_id = ? and action = 'AUTO_CLOSE'""",
                Integer.class, old)).isEqualTo(1);
    }

    @Test
    void aComplaintReopenedInTheMeantimeIsNotClosed() throws Exception {
        long id = resolvedDaysAgo(8);
        act(citizen, id, ComplaintAction.REOPEN, null).andExpect(status().isOk());
        scheduler.closeResolved();
        assertThat(row(id).get("status")).isEqualTo("REOPENED");
    }

    @Test
    void complaintsMergedIntoAnAutoClosedOneAreClosedToo() throws Exception {
        long main = file();
        long child = complaintService.file(new FileComplaintRequest(((Number) row(main).get("category_id")).longValue(),
                ward.getId(), "Same light", "Reported again by a neighbour.", "Main road"), List.of(), null,
                citizen.getId()).id();
        String body = """
                {"action":"MARK_DUPLICATE","parentTicketNo":"%s","version":%d}""".formatted(
                row(main).get("ticket_no"), version(child));
        mvc.perform(post("/api/v1/complaints/{id}/transitions", child).with(user(principal(officer))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        act(officer, main, ComplaintAction.ACCEPT_AND_ASSIGN, staff.getId()).andExpect(status().isOk());
        act(staff, main, ComplaintAction.START_WORK, null).andExpect(status().isOk());
        act(officer, main, ComplaintAction.RESOLVE, null).andExpect(status().isOk());
        jdbc.update(portable("update complaints set resolved_at = resolved_at - interval 8 day where id = ?"), main);

        scheduler.closeResolved();
        assertThat(row(main).get("status")).isEqualTo("CLOSED");
        assertThat(row(child).get("status")).isEqualTo("CLOSED");
    }
}
