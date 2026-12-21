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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Duplicates and followers (Phase 8): the similar check, following, the priority boost and the merge shortcut. */
class DuplicateIntegrationTest extends IntegrationTest {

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
    private Department department;
    private Category category;
    private User citizen;
    private User neighbour;
    private User officer;
    private User staff;

    @BeforeEach
    void setUp() {
        ward = createWard();
        department = createDepartment();
        citizen = createUser(Role.CITIZEN);
        neighbour = createUser(Role.CITIZEN);
        officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, ward, department));
        staff = createUser(Role.FIELD_STAFF);
        assignments.save(StaffAssignment.fieldStaff(staff, ward, department));
        category = newCategory(Priority.LOW);
    }

    private Category newCategory(Priority priority) {
        Category c = categories.save(new Category("Category " + UUID.randomUUID(), department, priority));
        slaRules.save(new SlaRule(c, 1, priority, Duration.ofHours(4), Duration.ofHours(14), false,
                Instant.now(), null, Instant.now()));
        return c;
    }

    private long file(User reporter, String title) {
        return file(reporter, title, category, ward);
    }

    private long file(User reporter, String title, Category inCategory, Ward inWard) {
        return complaintService.file(new FileComplaintRequest(inCategory.getId(), inWard.getId(), title,
                "Reported for the test.", "Main road"), List.of(), null, reporter.getId()).id();
    }

    private ResultActions similar(User user, String q) throws Exception {
        return mvc.perform(get("/api/v1/complaints/similar").with(user(principal(user)))
                .param("categoryId", category.getId().toString()).param("wardId", ward.getId().toString())
                .param("q", q));
    }

    private ResultActions follow(User user, long id) throws Exception {
        return mvc.perform(post("/api/v1/complaints/{id}/follow", id).with(user(principal(user))).with(csrf()));
    }

    private ResultActions act(User user, long id, ComplaintAction action, String note, Long assigneeId,
                              String parentTicketNo) throws Exception {
        long version = jdbc.queryForObject("select version from complaints where id = ?", Long.class, id);
        String body = """
                {"action":"%s","note":%s,"assigneeId":%s,"parentTicketNo":%s,"version":%d}""".formatted(action,
                note == null ? "null" : "\"" + note + "\"", assigneeId,
                parentTicketNo == null ? "null" : "\"" + parentTicketNo + "\"", version);
        return mvc.perform(post("/api/v1/complaints/{id}/transitions", id).with(user(principal(user))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String ticket(long id) {
        return jdbc.queryForObject("select ticket_no from complaints where id = ?", String.class, id);
    }

    private String priority(long id) {
        return jdbc.queryForObject("select priority from complaints where id = ?", String.class, id);
    }

    private int boosts(long id) {
        return jdbc.queryForObject("select count(*) from complaint_history where complaint_id = ? and action = ?",
                Integer.class, id, ComplaintAction.PRIORITY_BOOST.name());
    }

    // ------------------------------------------------------------------ similar

    @Test
    void similarFindsRecentOpenComplaintsWithASharedKeywordInTheSameCategoryAndWard() throws Exception {
        long match = file(citizen, "Water pipe burst at the school gate");
        file(citizen, "Garbage not collected");                                  // no shared word
        file(citizen, "Pipe leaking", newCategory(Priority.LOW), ward);          // other category
        file(citizen, "Pipe leaking", category, createWard());                   // other ward
        long old = file(citizen, "Old pipe burst");
        jdbc.update(portable("update complaints set created_at = created_at - interval 49 hour where id = ?"), old);
        long rejected = file(citizen, "Rejected pipe burst");
        act(officer, rejected, ComplaintAction.REJECT, "Private property", null, null).andExpect(status().isOk());

        similar(neighbour, "Burst pipes near the school")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(match))
                .andExpect(jsonPath("$[0].ticketNo").value(ticket(match)))
                .andExpect(jsonPath("$[0].people").value(1))
                .andExpect(jsonPath("$[0].yours").value(false))
                .andExpect(jsonPath("$[0].following").value(false))
                // Someone else's complaint: no name, email or phone of its reporter.
                .andExpect(content().string(not(containsString(citizen.getEmail()))))
                .andExpect(content().string(not(containsString(citizen.getFullName()))));
    }

    @Test
    void theBestMatchComesFirstAndAnEmptyTitleShowsAllRecentOnes() throws Exception {
        long oneWord = file(citizen, "Pipe problem");
        long threeWords = file(citizen, "Water pipe burst");
        file(citizen, "Garbage not collected");

        similar(neighbour, "burst water pipe").andExpect(jsonPath("$[0].id").value(threeWords))
                .andExpect(jsonPath("$[1].id").value(oneWord)).andExpect(jsonPath("$", hasSize(2)));
        similar(neighbour, "").andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void similarShowsWhatIsYoursAndWhatYouFollow() throws Exception {
        long mine = file(citizen, "Street light out");
        long theirs = file(neighbour, "Street light flickering");
        follow(citizen, theirs).andExpect(status().isOk());

        similar(citizen, "street light")
                .andExpect(jsonPath("$[?(@.id == %d)].yours".formatted(mine)).value(true))
                .andExpect(jsonPath("$[?(@.id == %d)].following".formatted(theirs)).value(true))
                .andExpect(jsonPath("$[?(@.id == %d)].people".formatted(theirs)).value(2));
    }

    @Test
    void onlyCitizensSearchAndFollow() throws Exception {
        long id = file(citizen, "Street light out");
        similar(officer, "light").andExpect(status().isForbidden());
        follow(officer, id).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/complaints/{id}/follow", id).with(user(principal(neighbour))))
                .andExpect(status().isForbidden());   // no CSRF token
    }

    // ------------------------------------------------------------------ follow

    @Test
    void followingTwiceIsTheSameAsOnce() throws Exception {
        long id = file(citizen, "Street light out");
        for (int i = 0; i < 2; i++) {
            follow(neighbour, id).andExpect(status().isOk())
                    .andExpect(jsonPath("$.ticketNo").value(ticket(id)))
                    .andExpect(jsonPath("$.people").value(2));
        }
        assertThat(jdbc.queryForObject("select count(*) from complaint_followers where complaint_id = ?",
                Integer.class, id)).isOne();
    }

    @Test
    void yourOwnClosedOrMergedComplaintsCantBeFollowed() throws Exception {
        long own = file(citizen, "Street light out");
        follow(citizen, own).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("already get its updates")));

        long rejected = file(citizen, "Street light out again");
        act(officer, rejected, ComplaintAction.REJECT, "Not ours", null, null).andExpect(status().isOk());
        follow(neighbour, rejected).andExpect(status().isConflict());

        long main = file(citizen, "Street light still out");
        long child = file(citizen, "Street light dark");
        act(officer, child, ComplaintAction.MARK_DUPLICATE, null, null, ticket(main)).andExpect(status().isOk());
        follow(neighbour, child).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString(ticket(main))));

        follow(neighbour, 999_999_999L).andExpect(status().isNotFound());
    }

    @Test
    void aFollowerGetsTheUpdatesWithAPublicLink() throws Exception {
        long id = file(citizen, "Street light out");
        follow(neighbour, id).andExpect(status().isOk());
        act(officer, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, staff.getId(), null).andExpect(status().isOk());

        mvc.perform(get("/api/v1/notifications").with(user(principal(neighbour))))
                .andExpect(jsonPath("$.content[0].type").value("ASSIGNED"))
                .andExpect(jsonPath("$.content[0].link").value("/track/" + ticket(id)));
        // A follower still can't open the complaint's own page (it has the reporter's details for staff).
        mvc.perform(get("/api/v1/complaints/{id}", id).with(user(principal(neighbour))))
                .andExpect(status().isNotFound());
    }

    @Test
    void myFollowedComplaintsAreListed() throws Exception {
        long first = file(citizen, "Street light out");
        long second = file(citizen, "Pothole on main road");
        follow(neighbour, first).andExpect(status().isOk());
        follow(neighbour, second).andExpect(status().isOk());

        mvc.perform(get("/api/v1/complaints/following").with(user(principal(neighbour))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].ticketNo").value(org.hamcrest.Matchers.containsInAnyOrder(
                        ticket(first), ticket(second))));
        mvc.perform(get("/api/v1/complaints/following").with(user(principal(citizen))))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    // ------------------------------------------------------------------ priority boost

    @Test
    void theFifthPersonRaisesThePriorityOnce() throws Exception {
        long id = file(citizen, "Street light out");
        for (int i = 1; i <= 3; i++) {
            follow(createUser(Role.CITIZEN), id).andExpect(jsonPath("$.priorityRaised").value(false));
        }
        assertThat(priority(id)).isEqualTo("LOW");
        follow(createUser(Role.CITIZEN), id).andExpect(jsonPath("$.people").value(5))
                .andExpect(jsonPath("$.priorityRaised").value(true));
        assertThat(priority(id)).isEqualTo("MEDIUM");
        follow(createUser(Role.CITIZEN), id).andExpect(jsonPath("$.priorityRaised").value(false));

        assertThat(priority(id)).isEqualTo("MEDIUM");
        assertThat(boosts(id)).isOne();
        assertThat(jdbc.queryForObject("""
                select note from complaint_history where complaint_id = ? and action = 'PRIORITY_BOOST'""",
                String.class, id)).isEqualTo("5 people have reported this problem, so its priority was raised "
                + "from Low to Medium.");
        assertThat(jdbc.queryForObject("""
                select count(*) from notifications where user_id = ? and complaint_id = ? and type = 'PRIORITY_RAISED'""",
                Integer.class, officer.getId(), id)).isOne();
    }

    @Test
    void mergingCountsTheMergedReporterToo() throws Exception {
        long main = file(citizen, "Street light out");
        for (int i = 0; i < 3; i++) {
            follow(createUser(Role.CITIZEN), main).andExpect(status().isOk());
        }
        long child = file(neighbour, "Street light dark");
        act(officer, child, ComplaintAction.MARK_DUPLICATE, null, null, ticket(main)).andExpect(status().isOk());

        assertThat(priority(main)).isEqualTo("MEDIUM");
        assertThat(boosts(main)).isOne();
    }

    @Test
    void sixPeopleFollowingAtOnceGiveSixFollowersAndOneBoost() throws Exception {
        long id = file(citizen, "Street light out");
        List<User> people = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            people.add(createUser(Role.CITIZEN));
        }
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(people.size())) {
            for (User person : people) {
                Callable<Integer> call = () -> {
                    start.await();
                    return follow(person, id).andReturn().getResponse().getStatus();
                };
                results.add(pool.submit(call));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(200);
            }
        }
        assertThat(jdbc.queryForObject("select count(*) from complaint_followers where complaint_id = ?",
                Integer.class, id)).isEqualTo(6);
        assertThat(boosts(id)).isOne();
        assertThat(priority(id)).isEqualTo("MEDIUM");
    }

    // ------------------------------------------------------------------ merge shortcut

    @Test
    void theMergeShortcutIsTheSameAsTheTransition() throws Exception {
        long main = file(citizen, "Street light out");
        long child = file(neighbour, "Street light dark");
        String body = """
                {"parentTicketNo":"%s","note":"Same pole","version":%d}""";

        mvc.perform(post("/api/v1/complaints/{id}/merge", child).with(user(principal(officer))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(ticket(main), 5)))
                .andExpect(status().isConflict());   // stale version
        mvc.perform(post("/api/v1/complaints/{id}/merge", child).with(user(principal(neighbour))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(ticket(main), 0)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/complaints/{id}/merge", child).with(user(principal(officer))).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(ticket(main), 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MERGED"))
                .andExpect(jsonPath("$.parentTicketNo").value(ticket(main)));
    }
}
