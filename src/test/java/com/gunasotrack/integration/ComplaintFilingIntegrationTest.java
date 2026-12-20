package com.gunasotrack.integration;

import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.complaint.ticket.TicketNumberService;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
import com.gunasotrack.sla.time.BusinessCalendar;
import com.gunasotrack.sla.time.BusinessCalendarProvider;
import com.gunasotrack.sla.time.BusinessTimeCalculator;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Filing, routing, viewing and public tracking, end to end against the real database. */
class ComplaintFilingIntegrationTest extends IntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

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
    private TicketNumberService tickets;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private BusinessCalendarProvider calendars;
    @Value("${app.storage-dir}")
    private String storageDir;

    private Ward ward;
    private Department department;
    private Category category;
    private User citizen;

    @BeforeEach
    void setUpWardDepartmentAndCategory() {
        ward = createWard();
        department = createDepartment();
        category = categories.save(new Category("Category " + UUID.randomUUID(), department, Priority.HIGH));
        slaRules.save(new SlaRule(category, 1, Priority.HIGH, Duration.ofHours(4), Duration.ofHours(14), true,
                Instant.now(), null, Instant.now()));
        citizen = createUser(Role.CITIZEN);
    }

    // ------------------------------------------------------------------ helpers

    private String json(String title) {
        return """
                {"categoryId":%d,"wardId":%d,"title":"%s","description":"Water has been leaking for two days.",
                 "locationText":"Near the school gate"}""".formatted(category.getId(), ward.getId(), title);
    }

    private MockMultipartHttpServletRequestBuilder fileRequest(String complaintJson, MockMultipartFile... photos) {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/complaints");
        request.file(new MockMultipartFile("complaint", "", MediaType.APPLICATION_JSON_VALUE, complaintJson.getBytes()));
        for (MockMultipartFile photo : photos) {
            request.file(photo);
        }
        return request;
    }

    private ResultActions file(User user, MockMultipartHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(user(principal(user))).with(csrf()));
    }

    private static MockMultipartFile png(String name) {
        return new MockMultipartFile("photos", name, "image/png", PNG);
    }

    private long fileOne(User reporter) throws Exception {
        String body = file(reporter, fileRequest(json("Pipe burst " + UUID.randomUUID().toString().substring(0, 8))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private Map<String, Object> row(long complaintId) {
        return jdbc.queryForMap("select * from complaints where id = ?", complaintId);
    }

    private User officerFor(Ward w, Department d) {
        User officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, w, d));
        return officer;
    }

    // ------------------------------------------------------------------ filing

    @Test
    void aCitizenFilesAComplaintWithAPhotoAndItReachesTheWardOfficer() throws Exception {
        User officer = officerFor(ward, department);

        String body = file(citizen, fileRequest(json("Pipe burst near the school"), png("pipe.png")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern("/api/v1/complaints/\\d+")))
                .andExpect(jsonPath("$.ticketNo", matchesPattern("GRV-\\d{4}-\\d{6}")))
                .andExpect(jsonPath("$.repeated").value(false))
                .andExpect(jsonPath("$.complaint.status").value("NEW"))
                .andExpect(jsonPath("$.complaint.slaStatus").value("ON_TRACK"))
                .andExpect(jsonPath("$.complaint.photos.length()").value(1))
                .andExpect(jsonPath("$.complaint.staff").doesNotExist())   // citizens never get the staff view
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll("^\\{\"id\":(\\d+).*", "$1"));

        Map<String, Object> saved = row(id);
        assertThat(saved.get("assigned_officer_id")).isEqualTo(officer.getId());
        assertThat(saved.get("department_id")).isEqualTo(department.getId());
        assertThat(saved.get("priority")).isEqualTo("HIGH");
        // Deadlines count office hours from filing (the rule uses business hours). Times are stored in UTC.
        Instant start = ((LocalDateTime) saved.get("sla_cycle_started_at")).toInstant(ZoneOffset.UTC);
        BusinessCalendar office = calendars.current();
        assertThat((LocalDateTime) saved.get("first_response_due_at")).isCloseTo(utc(
                BusinessTimeCalculator.addWorkingDuration(start, Duration.ofHours(4), office)), within(1, ChronoUnit.MILLIS));
        assertThat((LocalDateTime) saved.get("resolution_due_at")).isCloseTo(utc(
                BusinessTimeCalculator.addWorkingDuration(start, Duration.ofHours(14), office)), within(1, ChronoUnit.MILLIS));

        // The first, append-only history entry.
        assertThat(jdbc.queryForList("select action, from_status, to_status, actor_id from complaint_history where complaint_id = ?", id))
                .singleElement().satisfies(h -> {
                    assertThat(h.get("action")).isEqualTo("FILE");
                    assertThat(h.get("from_status")).isNull();
                    assertThat(h.get("to_status")).isEqualTo("NEW");
                    assertThat(h.get("actor_id")).isEqualTo(citizen.getId());
                });

        // The photo: stored under a random name, outside the web folder, with the detected type.
        Map<String, Object> photo = jdbc.queryForMap("select * from attachments where complaint_id = ?", id);
        assertThat(photo.get("kind")).isEqualTo("EVIDENCE");
        assertThat(photo.get("content_type")).isEqualTo("image/png");
        assertThat((String) photo.get("stored_name")).matches("[0-9a-f-]{36}\\.png");
        assertThat(Files.readAllBytes(Path.of(storageDir, (String) photo.get("stored_name")))).isEqualTo(PNG);
    }

    @Test
    void withoutAWardOfficerTheDepartmentHeadGetsItAndWithNeitherNobodyDoes() throws Exception {
        long unrouted = fileOne(citizen);
        assertThat(row(unrouted).get("assigned_officer_id")).isNull();

        User head = createUser(Role.DEPARTMENT_HEAD);
        assignments.save(StaffAssignment.head(head, department));
        assertThat(row(fileOne(citizen)).get("assigned_officer_id")).isEqualTo(head.getId());

        User officer = officerFor(ward, department);
        assertThat(row(fileOne(citizen)).get("assigned_officer_id")).isEqualTo(officer.getId());
    }

    @Test
    void aComplaintKeepsTheSlaRuleInForceWhenItWasFiled() throws Exception {
        long before = fileOne(citizen);
        SlaRule v2 = slaRules.save(new SlaRule(category, 2, Priority.HIGH, Duration.ofHours(1), Duration.ofHours(2), false,
                Instant.now(), null, Instant.now()));
        long after = fileOne(citizen);

        assertThat(jdbc.queryForObject("select r.version from complaints c join sla_rules r on r.id = c.sla_rule_id where c.id = ?",
                Integer.class, before)).isEqualTo(1);
        assertThat(row(after).get("sla_rule_id")).isEqualTo(v2.getId());
    }

    @Test
    void theFormIsValidated() throws Exception {
        file(citizen, fileRequest("{\"title\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItems(
                        "categoryId", "wardId", "title", "description", "locationText")));

        category.update(category.getName(), department, Priority.HIGH, false);
        categories.save(category);
        file(citizen, fileRequest(json("Valid title"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Choose a category from the list."));
    }

    @Test
    void photosAreCheckedAndNothingIsSavedWhenOneIsRefused() throws Exception {
        MockMultipartFile fake = new MockMultipartFile("photos", "photo.jpg", "image/jpeg", "<script>x</script>".getBytes());
        file(citizen, fileRequest(json("With a fake photo"), png("ok.png"), fake))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.detail").value("photo.jpg is not a JPEG, PNG or WebP image."));

        MockMultipartFile[] six = new MockMultipartFile[6];
        Arrays.setAll(six, i -> png("p" + i + ".png"));
        file(citizen, fileRequest(json("Too many photos"), six)).andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("select count(*) from complaints where reporter_id = ?", Integer.class,
                citizen.getId())).isZero();
    }

    @Test
    void onlyCitizensFileComplaints() throws Exception {
        file(createUser(Role.WARD_OFFICER), fileRequest(json("Staff filing"))).andExpect(status().isForbidden());
        mvc.perform(fileRequest(json("Anonymous")).with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void submittingTwiceWithTheSameKeyFilesOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = file(citizen, fileRequest(json("Double tap")).header("Idempotency-Key", key))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String ticket = first.replaceAll(".*?\"ticketNo\":\"([^\"]+)\".*", "$1");

        file(citizen, fileRequest(json("Double tap")).header("Idempotency-Key", key))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repeated").value(true))
                .andExpect(jsonPath("$.ticketNo").value(ticket));
        assertThat(jdbc.queryForObject("select count(*) from complaints where reporter_id = ?", Integer.class,
                citizen.getId())).isEqualTo(1);

        // Another citizen can't reuse someone's key.
        file(createUser(Role.CITIZEN), fileRequest(json("Someone else")).header("Idempotency-Key", key))
                .andExpect(status().isConflict());
    }

    @Test
    void ticketNumbersStayUniqueWhenManyComplaintsArriveAtOnce() throws Exception {
        int count = 50;
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int n = i;
                results.add(pool.submit(() -> complaintService.file(new FileComplaintRequest(category.getId(),
                        ward.getId(), "Parallel complaint " + n, "Filed at the same moment as others.",
                        "Main road"), List.of(), null, citizen.getId()).ticketNo()));
            }
            Set<String> ticketNumbers = new HashSet<>();
            for (Future<String> result : results) {
                ticketNumbers.add(result.get());
            }
            assertThat(ticketNumbers).hasSize(count);
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void theFirstTicketOfANewYearCreatesItsCounter() {
        int year = ThreadLocalRandom.current().nextInt(3000, 9000);
        jdbc.update("delete from ticket_sequences where seq_year = ?", year);

        String first = transactions.execute(status -> tickets.next(year));
        String second = transactions.execute(status -> tickets.next(year));

        assertThat(first).isEqualTo(TicketNumberService.format(year, 1));
        assertThat(second).isEqualTo(TicketNumberService.format(year, 2));
    }

    // ------------------------------------------------------------------ who sees what

    @Test
    void myComplaintsListsOnlyMine() throws Exception {
        long mine = fileOne(citizen);
        fileOne(createUser(Role.CITIZEN));

        mvc.perform(get("/api/v1/complaints/mine").with(user(principal(citizen))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(mine));
    }

    @Test
    void aComplaintIsVisibleToItsReporterAndTheRightStaffOnly() throws Exception {
        User officer = officerFor(ward, department);
        long id = fileOne(citizen);
        String url = "/api/v1/complaints/" + id;

        mvc.perform(get(url).with(user(principal(citizen)))).andExpect(status().isOk());
        mvc.perform(get(url).with(user(principal(officer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.staff.reporterEmail").value(citizen.getEmail()))
                .andExpect(jsonPath("$.staff.assignedOfficerName").value(officer.getFullName()));
        mvc.perform(get(url).with(user(principal(createUser(Role.AUDITOR))))).andExpect(status().isOk());

        // Not theirs: "not found", exactly like a complaint that doesn't exist (design D1).
        mvc.perform(get(url).with(user(principal(createUser(Role.CITIZEN))))).andExpect(status().isNotFound());
        mvc.perform(get(url).with(user(principal(officerFor(createWard(), department))))).andExpect(status().isNotFound());
        mvc.perform(get("/complaints/" + id).with(user(principal(createUser(Role.CITIZEN))))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/complaints/999999999").with(user(principal(citizen)))).andExpect(status().isNotFound());
    }

    @Test
    void photosAreServedOnlyToPeopleWhoMaySeeTheComplaint() throws Exception {
        String body = file(citizen, fileRequest(json("With photo"), png("pipe.png")))
                .andReturn().getResponse().getContentAsString();
        String photoUrl = body.replaceAll(".*?\"url\":\"([^\"]+)\".*", "$1");

        mvc.perform(get(photoUrl).with(user(principal(citizen))))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(PNG));
        mvc.perform(get(photoUrl).with(user(principal(createUser(Role.CITIZEN))))).andExpect(status().isNotFound());
        mvc.perform(get(photoUrl)).andExpect(status().isNotFound());   // the public sees only "after" photos
    }

    // ------------------------------------------------------------------ public tracking

    @Test
    void anyoneCanTrackByTicketNumberWithoutSeeingPersonalDetails() throws Exception {
        String body = file(citizen, fileRequest(json("Leak outside house 12"))).andReturn().getResponse().getContentAsString();
        String ticket = body.replaceAll(".*?\"ticketNo\":\"([^\"]+)\".*", "$1");

        mvc.perform(get("/api/v1/public/track/" + ticket.toLowerCase()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketNo").value(ticket))
                .andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.categoryName").value(category.getName()))
                .andExpect(jsonPath("$.timeline[0].actionLabel").value("Complaint filed"))
                .andExpect(content().string(not(containsString(citizen.getEmail()))))
                .andExpect(content().string(not(containsString(citizen.getFullName()))))
                .andExpect(content().string(not(containsString("house 12"))))           // the title
                .andExpect(content().string(not(containsString("school gate"))))        // the location
                .andExpect(content().string(not(containsString("leaking"))));           // the description

        mvc.perform(get("/api/v1/public/track/GRV-1999-000001")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/public/track/not-a-ticket")).andExpect(status().isNotFound());
        mvc.perform(get("/track/" + ticket)).andExpect(status().isOk());
    }

    @Test
    void theFilingFormListsOnlyActiveChoices() throws Exception {
        mvc.perform(get("/api/v1/public/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == %d)].departmentName".formatted(category.getId()))
                        .value(department.getName()));
        ward.setActive(false);
        wards.save(ward);
        mvc.perform(get("/api/v1/public/wards"))
                .andExpect(jsonPath("$[?(@.id == %d)]".formatted(ward.getId())).isEmpty());
    }

    @Test
    void citizenPagesAreForCitizens() throws Exception {
        mvc.perform(get("/complaints/new").with(user(principal(citizen)))).andExpect(status().isOk());
        mvc.perform(get("/complaints/mine").with(user(principal(citizen)))).andExpect(status().isOk());
        mvc.perform(get("/complaints/new").with(user(principal(createUser(Role.WARD_OFFICER))))).andExpect(status().isForbidden());
    }
}
