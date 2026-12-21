package com.gunasotrack.config;

import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.DepartmentRepository;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.Holiday;
import com.gunasotrack.sla.HolidayRepository;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Fills an empty database with demo data when app.seed-demo-data (SEED_DEMO_DATA) is true:
 * 9 wards, 6 departments, 6 categories with version 1 of their SLA rules, a few holidays and one account per role.
 * Each group is only inserted when its table is empty, so restarts never duplicate anything.
 */
@Component
@ConditionalOnProperty(name = "app.seed-demo-data", havingValue = "true")
@Order(1)   // before DemoComplaintSeeder, which needs these wards, categories and accounts
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    /** Shown on the sign-in page in demo mode, so it is not a secret. */
    public static final String DEMO_PASSWORD = "Demo@1234";

    public record DemoAccount(Role role, String name, String email, String scope) {
        public String roleLabel() {
            return role.getLabel();
        }
    }

    public static final List<DemoAccount> DEMO_ACCOUNTS = List.of(
            new DemoAccount(Role.CITIZEN, "Sita Sharma", "citizen@gunasotrack.test", "Files and tracks complaints"),
            new DemoAccount(Role.FIELD_STAFF, "Ram Thapa", "staff.ward5@gunasotrack.test", "Water Supply, Ward 5"),
            new DemoAccount(Role.WARD_OFFICER, "Gita Adhikari", "officer.ward5@gunasotrack.test", "All departments, Ward 5"),
            new DemoAccount(Role.WARD_OFFICER, "Hari Gurung", "officer.ward7@gunasotrack.test", "All departments, Ward 7"),
            new DemoAccount(Role.DEPARTMENT_HEAD, "Kamala Rai", "head.water@gunasotrack.test", "Water Supply, every ward"),
            new DemoAccount(Role.ADMIN, "Suresh KC", "admin@gunasotrack.test", "Setup and users"),
            new DemoAccount(Role.AUDITOR, "Anita Shrestha", "auditor@gunasotrack.test", "Read-only, everything"));

    static final String WATER = "Water Supply";
    private static final List<String> DEPARTMENTS = List.of(
            WATER, "Electricity & Streetlights", "Waste Management", "Infrastructure", "Roads", "Public Health");

    /** With 10:00-17:00 office hours, one working day is 7 working hours. */
    private static final Duration WORKING_DAY = Duration.ofHours(7);

    private record CategorySeed(String name, String department, Priority priority,
                                Duration firstResponse, Duration resolution) {
    }

    private static final List<CategorySeed> CATEGORIES = List.of(
            new CategorySeed("Water pipe burst / no water", WATER, Priority.HIGH,
                    Duration.ofHours(4), WORKING_DAY.multipliedBy(2)),
            new CategorySeed("Streetlight not working", "Electricity & Streetlights", Priority.MEDIUM,
                    WORKING_DAY, WORKING_DAY.multipliedBy(5)),
            new CategorySeed("Garbage not collected", "Waste Management", Priority.MEDIUM,
                    WORKING_DAY, WORKING_DAY.multipliedBy(2)),
            new CategorySeed("Drain blocked / flooding", "Infrastructure", Priority.HIGH,
                    Duration.ofHours(4), WORKING_DAY.multipliedBy(3)),
            new CategorySeed("Road pothole / damage", "Roads", Priority.LOW,
                    WORKING_DAY.multipliedBy(2), WORKING_DAY.multipliedBy(15)),
            new CategorySeed("Stray animals / public nuisance", "Public Health", Priority.LOW,
                    WORKING_DAY.multipliedBy(2), WORKING_DAY.multipliedBy(7)));

    private final WardRepository wards;
    private final DepartmentRepository departments;
    private final CategoryRepository categories;
    private final SlaRuleRepository slaRules;
    private final HolidayRepository holidays;
    private final UserRepository users;
    private final StaffAssignmentRepository assignments;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public DemoDataSeeder(WardRepository wards, DepartmentRepository departments, CategoryRepository categories,
                          SlaRuleRepository slaRules, HolidayRepository holidays, UserRepository users,
                          StaffAssignmentRepository assignments, PasswordEncoder passwordEncoder, Clock clock) {
        this.wards = wards;
        this.departments = departments;
        this.categories = categories;
        this.slaRules = slaRules;
        this.holidays = holidays;
        this.users = users;
        this.assignments = assignments;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /** Example dates only: administrators keep the real list up to date each year. */
    private static final List<Holiday> HOLIDAYS = List.of(
            new Holiday(LocalDate.of(2027, 1, 11), "Prithvi Jayanti"),
            new Holiday(LocalDate.of(2027, 1, 30), "Martyrs' Day"),
            new Holiday(LocalDate.of(2027, 5, 1), "Labour Day"));

    /** Adds whatever is missing, item by item, so it is safe on every start and on a partly filled database. */
    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Instant now = clock.instant();
        int added = 0;

        for (int n = 1; n <= 9; n++) {
            if (wards.findByWardNo(n).isEmpty()) {
                wards.save(new Ward(n, "Ward No. " + n));
                added++;
            }
        }
        for (String name : DEPARTMENTS) {
            if (departments.findByName(name).isEmpty()) {
                departments.save(new Department(name));
                added++;
            }
        }
        for (CategorySeed seed : CATEGORIES) {
            if (categories.findByName(seed.name()).isEmpty()) {
                Category category = categories.save(new Category(seed.name(), department(seed.department()), seed.priority()));
                slaRules.save(new SlaRule(category, 1, seed.priority(), seed.firstResponse(), seed.resolution(),
                        true, now, null, now));
                added++;
            }
        }
        for (Holiday holiday : HOLIDAYS) {
            if (!holidays.existsByDate(holiday.getDate())) {
                holidays.save(new Holiday(holiday.getDate(), holiday.getName()));
                added++;
            }
        }
        added += seedAccounts(now);

        if (added > 0) {
            log.info("Demo data: added {} missing wards, departments, categories, holidays and accounts", added);
        }
    }

    private int seedAccounts(Instant now) {
        String hash = null;
        int added = 0;
        for (DemoAccount account : DEMO_ACCOUNTS) {
            if (users.existsByEmail(account.email())) {
                continue;
            }
            if (hash == null) {
                hash = passwordEncoder.encode(DEMO_PASSWORD); // BCrypt is slow on purpose: hash once
            }
            User user = users.save(new User(account.name(), account.email(), null, hash, account.role(), now));
            switch (account.email()) {
                case "staff.ward5@gunasotrack.test" ->
                        assignments.save(StaffAssignment.fieldStaff(user, ward(5), department(WATER)));
                case "officer.ward5@gunasotrack.test" ->
                        departments.findAll().forEach(d -> assignments.save(StaffAssignment.officer(user, ward(5), d)));
                case "officer.ward7@gunasotrack.test" ->
                        departments.findAll().forEach(d -> assignments.save(StaffAssignment.officer(user, ward(7), d)));
                case "head.water@gunasotrack.test" ->
                        assignments.save(StaffAssignment.head(user, department(WATER)));
                default -> { /* citizen, admin and auditor have no ward or department */ }
            }
            added++;
        }
        return added;
    }

    private Department department(String name) {
        return departments.findByName(name).orElseThrow(() -> new IllegalStateException("Missing department " + name));
    }

    private Ward ward(int number) {
        return wards.findByWardNo(number).orElseThrow(() -> new IllegalStateException("Missing ward " + number));
    }
}
