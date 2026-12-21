package com.gunasotrack.config;

import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.api.WorkflowDtos.CommentRequest;
import com.gunasotrack.complaint.api.WorkflowDtos.TransitionRequest;
import com.gunasotrack.complaint.comment.CommentService;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.duplicate.DuplicateService;
import com.gunasotrack.complaint.escalation.EscalationService;
import com.gunasotrack.complaint.workflow.TransitionService;
import com.gunasotrack.feedback.FeedbackDtos.FeedbackRequest;
import com.gunasotrack.feedback.FeedbackService;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.DepartmentRepository;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Sample complaints for the demo, so the dashboards, reports, case list and escalations have something to show on
 * a fresh deployment. Runs after {@link DemoDataSeeder}, only when the complaints table is empty, and only in demo
 * mode ({@code SEED_DEMO_DATA=true}; {@code app.seed-demo-complaints=false} turns this part off).
 *
 * <p>Nothing is written directly: each complaint is filed, assigned, worked on, escalated and closed through the
 * same services the API uses, with the {@link DemoClock} wound back to the moment each step "happened". Ticket
 * numbers, deadlines in office time, history, notifications and met/missed outcomes are therefore exactly what the
 * application would have produced. Between steps the deadline check runs every 3 hours of the past, as the
 * scheduler would have, so overdue complaints carry their escalations from the right day.
 */
@Component
@ConditionalOnProperty(name = {"app.seed-demo-data", "app.seed-demo-complaints"}, havingValue = "true")
@Order(2)
public class DemoComplaintSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoComplaintSeeder.class);

    private static final Duration CHECK_EVERY = Duration.ofHours(3);
    private static final Set<ComplaintStatus> RUNNING = EnumSet.of(ComplaintStatus.NEW, ComplaintStatus.ASSIGNED,
            ComplaintStatus.IN_PROGRESS, ComplaintStatus.ON_HOLD, ComplaintStatus.REOPENED);

    // Categories (see DemoDataSeeder)
    private static final String WATER = "Water pipe burst / no water";
    private static final String STREETLIGHT = "Streetlight not working";
    private static final String GARBAGE = "Garbage not collected";
    private static final String DRAIN = "Drain blocked / flooding";

    // Demo accounts listed on the sign-in page
    private static final String SITA = "citizen@gunasotrack.test";
    private static final String RAM = "staff.ward5@gunasotrack.test";
    private static final String GITA = "officer.ward5@gunasotrack.test";
    private static final String HARI = "officer.ward7@gunasotrack.test";

    // Extra people so the data looks like a real ward's (same demo password, not listed on the sign-in page)
    private static final String BIMALA = "bimala.poudel@gunasotrack.test";
    private static final String PRAKASH = "prakash.bhandari@gunasotrack.test";
    private static final String NIRMALA = "nirmala.karki@gunasotrack.test";
    private static final String BIKASH = "bikash.magar@gunasotrack.test";
    private static final String SABITA = "sabita.gautam@gunasotrack.test";
    private static final String DIPAK = "dipak.yadav@gunasotrack.test";
    private static final String SUNITA = "sunita.tamang@gunasotrack.test";

    private record Person(String name, String email, Role role, Integer wardNo, String department) {
    }

    private static final List<Person> EXTRA_PEOPLE = List.of(
            new Person("Bimala Poudel", BIMALA, Role.CITIZEN, null, null),
            new Person("Prakash Bhandari", PRAKASH, Role.CITIZEN, null, null),
            new Person("Nirmala Karki", NIRMALA, Role.CITIZEN, null, null),
            new Person("Bikash Magar", BIKASH, Role.FIELD_STAFF, 5, "Electricity & Streetlights"),
            new Person("Sabita Gautam", SABITA, Role.FIELD_STAFF, 5, "Infrastructure"),
            new Person("Dipak Yadav", DIPAK, Role.FIELD_STAFF, 7, DemoDataSeeder.WATER),
            new Person("Sunita Tamang", SUNITA, Role.FIELD_STAFF, 7, "Waste Management"));

    private final ComplaintRepository complaints;
    private final ComplaintService filing;
    private final TransitionService transitions;
    private final CommentService comments;
    private final FeedbackService feedback;
    private final DuplicateService duplicates;
    private final EscalationService escalation;
    private final UserRepository users;
    private final WardRepository wards;
    private final DepartmentRepository departments;
    private final CategoryRepository categories;
    private final StaffAssignmentRepository assignments;
    private final PasswordEncoder passwordEncoder;
    private final DemoClock clock;

    public DemoComplaintSeeder(ComplaintRepository complaints, ComplaintService filing, TransitionService transitions,
                               CommentService comments, FeedbackService feedback, DuplicateService duplicates,
                               EscalationService escalation, UserRepository users, WardRepository wards,
                               DepartmentRepository departments, CategoryRepository categories,
                               StaffAssignmentRepository assignments, PasswordEncoder passwordEncoder, Clock clock) {
        this.complaints = complaints;
        this.filing = filing;
        this.transitions = transitions;
        this.comments = comments;
        this.feedback = feedback;
        this.duplicates = duplicates;
        this.escalation = escalation;
        this.users = users;
        this.wards = wards;
        this.departments = departments;
        this.categories = categories;
        this.assignments = assignments;
        this.passwordEncoder = passwordEncoder;
        if (!(clock instanceof DemoClock demoClock)) {
            throw new IllegalStateException("Demo complaints need the DemoClock (see TimeConfig)");
        }
        this.clock = demoClock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (complaints.count() > 0) {
            return;   // never on a database that already has complaints
        }
        int filed = seed();
        log.info("Demo data: added {} sample complaints", filed);
    }

    /** Adds the sample complaints whatever is already there; returns how many were filed. */
    public int seed() {
        addExtraPeople();
        Instant now = clock.instant();
        List<Story> stories = new ArrayList<>();
        try {
            // In the order they were filed, so ticket numbers follow the dates.
            stories.add(closedWithTopRating(now));
            stories.add(streetlightFixedLate(now));
            stories.add(garbageCollectedNextDay(now));
            stories.add(waterInWard7FixedLate(now));
            stories.add(drainCleared(now));
            stories.add(autoClosedWithoutReply(now));
            stories.add(leakingValveFixedSameDay(now));
            stories.add(rejectedPrivateConnection(now));
            stories.add(reopenedOnceThenFixed(now));
            stories.add(duplicateMergedAndClosed(now));
            stories.add(overdueAndCritical(now));
            stories.add(onHoldWaitingForParts(now));
            stories.add(fixedWaitingForTheCitizen(now));
            stories.add(garbageAtRisk(now));
            stories.add(newWaterComplaintNotAnswered(now));
            stories.add(staffAskedToResolve(now));
            stories.add(wardWithoutOfficerGoesToTheHead(now));
            stories.add(justFiled(now));
        } finally {
            clock.backToNow();
        }
        return stories.stream().mapToInt(s -> s.filed.size()).sum();
    }

    // ------------------------------------------------------------------ the stories

    private Story closedWithTopRating(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(150)));
        long id = s.file(SITA, WATER, 5, "No water in Shanti Tole since this morning",
                "There has been no water in the taps of the whole tole since 6 am. The main pipe near the temple is"
                        + " leaking badly.", "Shanti Tole, near the Ganesh temple");
        s.after(Duration.ofHours(2)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, "Please check the main line.", RAM);
        s.after(Duration.ofHours(1)).act(RAM, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofHours(20)).act(GITA, id, ComplaintAction.RESOLVE,
                "Replaced 3 metres of the main pipe and the joint near the temple.", null);
        s.after(Duration.ofHours(3)).act(SITA, id, ComplaintAction.CONFIRM, null, null);
        s.rate(SITA, id, 5, "Fixed in a day. Thank you!");
        return s.finish();
    }

    private Story streetlightFixedLate(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(120)));
        long id = s.file(PRAKASH, STREETLIGHT, 5, "Three streetlights off on the school road",
                "The three lights between the school gate and the bridge have been off for a week. Children walk"
                        + " home in the dark.", "School road, between the gate and the bridge");
        s.after(Duration.ofDays(1)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, BIKASH);
        s.after(Duration.ofDays(2)).act(BIKASH, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofDays(7)).act(GITA, id, ComplaintAction.RESOLVE,
                "Replaced two lamps and a burnt cable once the parts came from the store.", null);
        s.after(Duration.ofDays(1)).act(PRAKASH, id, ComplaintAction.CONFIRM, null, null);
        s.rate(PRAKASH, id, 2, "It took more than a week.");
        return s.finish();
    }

    private Story garbageCollectedNextDay(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(95)));
        long id = s.file(BIMALA, GARBAGE, 7, "Garbage not collected for four days",
                "The collection truck has not come to our street since Sunday and the bins are overflowing.",
                "Bhanu Marg, house no. 42 onwards");
        s.after(Duration.ofHours(3)).act(HARI, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, SUNITA);
        s.after(Duration.ofHours(2)).act(SUNITA, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofHours(22)).act(HARI, id, ComplaintAction.RESOLVE, "Collected; the route is back on schedule.", null);
        s.after(Duration.ofHours(5)).act(BIMALA, id, ComplaintAction.CONFIRM, null, null);
        s.rate(BIMALA, id, 4, null);
        return s.finish();
    }

    private Story waterInWard7FixedLate(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(70)));
        long id = s.file(NIRMALA, WATER, 7, "Muddy water from the taps",
                "Since yesterday the tap water is brown and smells. Several houses on our lane have the same problem.",
                "Pipal Chowk lane, behind the health post");
        s.after(Duration.ofHours(4)).act(HARI, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, DIPAK);
        s.after(Duration.ofHours(20)).act(DIPAK, id, ComplaintAction.START_WORK, null, null);
        s.comment(DIPAK, id, "A cracked pipe lets drain water in; the whole section must be replaced.", true);
        s.after(Duration.ofDays(4)).act(HARI, id, ComplaintAction.RESOLVE,
                "Replaced the cracked section and flushed the line.", null);
        s.after(Duration.ofDays(1)).act(NIRMALA, id, ComplaintAction.CONFIRM, null, null);
        s.rate(NIRMALA, id, 3, "Clean water again, but it took long.");
        return s.finish();
    }

    private Story drainCleared(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(40)));
        long id = s.file(SITA, DRAIN, 5, "Blocked drain floods the road when it rains",
                "The drain at the corner is full of plastic. Even light rain floods the road and the shops.",
                "Corner of Mahendra Path and the vegetable market");
        s.after(Duration.ofHours(2)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, SABITA);
        s.after(Duration.ofHours(3)).act(SABITA, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofDays(1)).act(GITA, id, ComplaintAction.RESOLVE, "Drain cleared and a grate fitted.", null);
        s.after(Duration.ofHours(6)).act(SITA, id, ComplaintAction.CONFIRM, null, null);
        s.rate(SITA, id, 5, null);
        return s.finish();
    }

    private Story autoClosedWithoutReply(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(25)));
        long id = s.file(PRAKASH, GARBAGE, 7, "Dead animal on the riverside path",
                "A dead dog has been lying on the riverside walking path for two days.", "Riverside path near the bridge");
        s.after(Duration.ofHours(2)).act(HARI, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, SUNITA);
        s.after(Duration.ofHours(1)).act(SUNITA, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofDays(3)).act(HARI, id, ComplaintAction.RESOLVE,
                "Removed and the area disinfected (the truck was out of service for two days).", null);
        s.after(Duration.ofDays(7).plusHours(1)).autoClose(id);
        return s.finish();
    }

    private Story leakingValveFixedSameDay(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(21)));
        long id = s.file(PRAKASH, WATER, 5, "Valve leaking at the tole water tank",
                "The valve under the tole water tank is leaking and the tank is empty by noon.",
                "Tole water tank, Ward 5 north");
        s.after(Duration.ofHours(1)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, RAM);
        s.after(Duration.ofHours(1)).act(RAM, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofHours(3)).act(GITA, id, ComplaintAction.RESOLVE, "Valve washer replaced.", null);
        s.after(Duration.ofHours(20)).act(PRAKASH, id, ComplaintAction.CONFIRM, null, null);
        s.rate(PRAKASH, id, 4, null);
        return s.finish();
    }

    private Story rejectedPrivateConnection(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(18)));
        long id = s.file(BIMALA, WATER, 5, "Leaking pipe inside my compound",
                "The pipe from the meter to my kitchen is leaking under the floor.", "Ward 5, house of Bimala Poudel");
        s.after(Duration.ofHours(2)).act(GITA, id, ComplaintAction.REJECT,
                "This pipe is after the meter, so it is a private connection. Please call a plumber.", null);
        return s.finish();
    }

    private Story reopenedOnceThenFixed(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(15)));
        long id = s.file(NIRMALA, STREETLIGHT, 5, "Streetlight blinking all night",
                "The light outside the community hall blinks on and off all night.", "In front of the community hall");
        s.after(Duration.ofHours(5)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, BIKASH);
        s.after(Duration.ofDays(1)).act(BIKASH, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofHours(4)).act(GITA, id, ComplaintAction.RESOLVE, "Replaced the starter.", null);
        s.after(Duration.ofDays(1)).act(NIRMALA, id, ComplaintAction.REOPEN,
                "It worked for one night and now it blinks again.", null);
        s.after(Duration.ofHours(3)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, "Please replace the fitting.", BIKASH);
        s.after(Duration.ofHours(20)).act(BIKASH, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofHours(5)).act(GITA, id, ComplaintAction.RESOLVE, "Replaced the whole fitting.", null);
        s.after(Duration.ofDays(1)).act(NIRMALA, id, ComplaintAction.CONFIRM, null, null);
        s.rate(NIRMALA, id, 4, "Second time it was fixed properly.");
        return s.finish();
    }

    private Story duplicateMergedAndClosed(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(12)));
        long main = s.file(SITA, WATER, 5, "Water pipe burst on the main road",
                "Water is gushing from a burst pipe on the main road and flowing into the shops.",
                "Main road, in front of the bank");
        s.after(Duration.ofHours(1));
        long copy = s.file(PRAKASH, WATER, 5, "Burst pipe flooding the main road",
                "A big pipe has burst in front of the bank. The road is full of water.", "Main road near the bank");
        s.after(Duration.ofHours(1)).merge(GITA, copy, main);
        s.after(Duration.ofMinutes(10)).act(GITA, main, ComplaintAction.ACCEPT_AND_ASSIGN, "Urgent: road flooding.", RAM);
        s.after(Duration.ofMinutes(30)).act(RAM, main, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofDays(3)).act(GITA, main, ComplaintAction.RESOLVE,
                "Pipe clamped the same day; the section was replaced once the road could be dug up.", null);
        s.after(Duration.ofHours(18)).act(SITA, main, ComplaintAction.CONFIRM, null, null);
        s.rate(SITA, main, 5, null);
        return s.finish();
    }

    private Story overdueAndCritical(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(10)));
        long id = s.file(BIMALA, WATER, 5, "No drinking water in Ward 5 lower tole",
                "The lower tole has had no drinking water for two days. Families are buying jars of water.",
                "Lower tole, below the school");
        s.after(Duration.ofHours(3)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, RAM);
        s.after(Duration.ofHours(2)).act(RAM, id, ComplaintAction.START_WORK, null, null);
        s.comment(RAM, id, "The pump motor at the reservoir is burnt; waiting for a replacement.", true);
        s.after(Duration.ofDays(1));
        s.follow(SITA, id);
        s.after(Duration.ofDays(2)).comment(BIMALA, id, "Still no water. When will it be fixed?", false);
        s.follow(PRAKASH, id);
        return s.finish();
    }

    private Story onHoldWaitingForParts(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(6)));
        long id = s.file(SITA, WATER, 5, "Low water pressure on the upper floors",
                "For a week water does not reach the first floor. The ground floor tap is very weak.",
                "Hill side houses, Ward 5");
        s.after(Duration.ofHours(4)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, RAM);
        s.after(Duration.ofHours(3)).act(RAM, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofDays(1)).act(GITA, id, ComplaintAction.PUT_ON_HOLD,
                "Waiting for a new pressure valve from the central store.", null);
        return s.finish();
    }

    private Story fixedWaitingForTheCitizen(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(5)));
        long id = s.file(SITA, DRAIN, 5, "Open drain cover near the bus stop",
                "The drain cover near the bus stop is broken and open. Someone could fall in at night.",
                "Bus stop on Mahendra Path");
        s.after(Duration.ofHours(1)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, "Safety risk, please go today.", SABITA);
        s.after(Duration.ofHours(2)).act(SABITA, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofDays(2)).act(GITA, id, ComplaintAction.RESOLVE, "New concrete cover fitted.", null);
        return s.finish();
    }

    private Story garbageAtRisk(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(2)));
        long id = s.file(NIRMALA, GARBAGE, 7, "Overflowing bins at the market",
                "The bins at the vegetable market have not been emptied and the smell is very bad.",
                "Ward 7 vegetable market");
        s.after(Duration.ofHours(2)).act(HARI, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, SUNITA);
        return s.finish();
    }

    private Story newWaterComplaintNotAnswered(Instant now) {
        Story s = new Story(now.minus(Duration.ofDays(1)).minus(Duration.ofHours(6)));
        s.file(PRAKASH, WATER, 7, "Public tap broken at the chowk",
                "The public tap at the chowk is broken and water runs all day.", "Ward 7 chowk, public tap");
        return s.finish();
    }

    private Story staffAskedToResolve(Instant now) {
        Story s = new Story(now.minus(Duration.ofHours(9)));
        long id = s.file(BIMALA, STREETLIGHT, 5, "Streetlight pole leaning after the storm",
                "The pole near the temple is leaning after last night's storm and the light is off.",
                "Next to the Ganesh temple");
        s.after(Duration.ofHours(1)).act(GITA, id, ComplaintAction.ACCEPT_AND_ASSIGN, null, BIKASH);
        s.after(Duration.ofHours(1)).act(BIKASH, id, ComplaintAction.START_WORK, null, null);
        s.after(Duration.ofHours(4)).act(BIKASH, id, ComplaintAction.REQUEST_RESOLUTION,
                "Pole straightened and fixed, light working. Please check and close.", null);
        return s.finish();
    }

    private Story wardWithoutOfficerGoesToTheHead(Instant now) {
        Story s = new Story(now.minus(Duration.ofHours(6)));
        s.file(NIRMALA, WATER, 3, "No water supply in Ward 3 since yesterday",
                "The whole of our street in Ward 3 has had no water since yesterday evening.", "Ward 3, Durbar Marg");
        return s.finish();
    }

    private Story justFiled(Instant now) {
        Story s = new Story(now.minus(Duration.ofHours(2)));
        s.file(SITA, STREETLIGHT, 5, "Streetlight off at the temple square",
                "The only light at the temple square has been off for three nights.", "Temple square, Ward 5");
        return s.finish();
    }

    // ------------------------------------------------------------------ playing a story

    /**
     * One complaint's life (or two, for the merge), played in time order: each step moves the clock forward and
     * runs the deadline check every 3 hours on the way, like the scheduler.
     */
    private final class Story {

        private Instant time;
        private final List<Long> filed = new ArrayList<>();

        Story(Instant start) {
            time = start;
            clock.setTo(time);
        }

        Story after(Duration wait) {
            moveTo(time.plus(wait));
            return this;
        }

        long file(String reporter, String category, int wardNo, String title, String description, String location) {
            FileComplaintRequest request = new FileComplaintRequest(categories.findByName(category).orElseThrow().getId(),
                    ward(wardNo).getId(), title, description, location);
            long id = filing.file(request, null, null, user(reporter).getId()).id();
            filed.add(id);
            return id;
        }

        void act(String actor, long id, ComplaintAction action, String note, String assignee) {
            Long assigneeId = assignee == null ? null : user(assignee).getId();
            transitions.apply(id, new TransitionRequest(action, note, assigneeId, null, version(id)), principal(actor));
        }

        void merge(String actor, long copy, long main) {
            String mainTicket = complaints.findById(main).orElseThrow().getTicketNo();
            transitions.apply(copy, new TransitionRequest(ComplaintAction.MARK_DUPLICATE,
                    "Same burst pipe as " + mainTicket + ".", null, mainTicket, version(copy)), principal(actor));
        }

        void comment(String author, long id, String text, boolean internal) {
            comments.add(id, new CommentRequest(text, internal), principal(author));
        }

        void follow(String citizen, long id) {
            duplicates.follow(id, user(citizen).getId());
        }

        void rate(String reporter, long id, int stars, String comment) {
            after(Duration.ofMinutes(30));
            feedback.give(id, new FeedbackRequest(stars, comment), principal(reporter));
        }

        void autoClose(long id) {
            transitions.autoClose(id, time.minus(Duration.ofDays(7)),
                    "Closed automatically: no reply from the citizen within 7 days of the fix.");
        }

        /** Plays the deadline checks from the last step up to the real present, then one check now. */
        Story finish() {
            moveTo(Clock.systemUTC().instant());
            filed.stream().filter(this::running).forEach(escalation::check);
            return this;
        }

        /**
         * Checks every 3 hours strictly between the last step and the next, like the scheduler; not at the next
         * step's own moment, which would make every escalation land in the same minute as the staff's action.
         */
        private void moveTo(Instant target) {
            List<Long> running = filed.stream().filter(this::running).toList();
            if (!running.isEmpty()) {
                for (Instant t = time.plus(CHECK_EVERY); t.isBefore(target); t = t.plus(CHECK_EVERY)) {
                    clock.setTo(t);
                    running.forEach(escalation::check);
                }
            }
            time = target;
            clock.setTo(time);
        }

        private boolean running(long id) {
            return RUNNING.contains(complaints.findById(id).orElseThrow().getStatus());
        }

        private long version(long id) {
            return complaints.findById(id).orElseThrow().getVersion();
        }
    }

    // ------------------------------------------------------------------ people and places

    private void addExtraPeople() {
        String hash = null;
        for (Person person : EXTRA_PEOPLE) {
            if (users.existsByEmail(person.email())) {
                continue;
            }
            if (hash == null) {
                hash = passwordEncoder.encode(DemoDataSeeder.DEMO_PASSWORD);
            }
            User user = users.save(new User(person.name(), person.email(), null, hash, person.role(), clock.instant()));
            if (person.role() == Role.FIELD_STAFF) {
                assignments.save(StaffAssignment.fieldStaff(user, ward(person.wardNo()), department(person.department())));
            }
        }
    }

    private User user(String email) {
        return users.findByEmail(email).orElseThrow(() -> new IllegalStateException("Missing demo user " + email));
    }

    private AppUserDetails principal(String email) {
        return new AppUserDetails(user(email), clock.instant());
    }

    private Ward ward(int number) {
        return wards.findByWardNo(number).orElseThrow(() -> new IllegalStateException("Missing ward " + number));
    }

    private Department department(String name) {
        return departments.findByName(name).orElseThrow(() -> new IllegalStateException("Missing department " + name));
    }
}
