package com.gunasotrack.support;

import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.DepartmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Base class for tests that start the whole application against a real database.
 * The database is shared by all tests and not cleaned between them, so every test creates its own uniquely named
 * data (random emails, ward numbers and department names) and never depends on what other tests left behind.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@NeedsDatabase
public abstract class IntegrationTest {

    public static final String PASSWORD = "Secret@123";

    /** True when the tests run against PostgreSQL ({@code -Dit.db.url=jdbc:postgresql:...}); otherwise MySQL or MariaDB. */
    protected static final boolean POSTGRES =
            String.valueOf(System.getProperty("it.db.url")).startsWith("jdbc:postgresql:");

    @Autowired
    protected UserRepository users;
    @Autowired
    protected WardRepository wards;
    @Autowired
    protected DepartmentRepository departments;
    @Autowired
    protected PasswordEncoder passwordEncoder;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        IntegrationTestDatabase.register(registry);
    }

    protected User createUser(Role role) {
        String email = role.name().toLowerCase() + "-" + UUID.randomUUID() + "@test.local";
        return users.save(new User("Test " + role.getLabel(), email, null, passwordEncoder.encode(PASSWORD), role,
                Instant.now()));
    }

    protected Ward createWard() {
        int number = ThreadLocalRandom.current().nextInt(1_000, 1_000_000_000);
        return wards.save(new Ward(number, "Test ward " + number));
    }

    protected Department createDepartment() {
        return departments.save(new Department("Test department " + UUID.randomUUID()));
    }

    /**
     * The tests' own set-up SQL is written the MySQL way, {@code created_at - interval 2 day}. PostgreSQL says the same
     * thing as {@code created_at - (2 * interval '1 day')}, so on PostgreSQL this rewrites it. Only for test set-up.
     */
    protected static String portable(String sql) {
        return POSTGRES ? sql.replaceAll("interval (\\?|\\d+) (minute|hour|day)", "($1 * interval '1 $2')") : sql;
    }

    /** A stored time read with JDBC, as UTC: the MySQL driver gives a LocalDateTime, the PostgreSQL one a Timestamp. */
    protected static LocalDateTime utcTime(Object stored) {
        return stored instanceof Timestamp t ? LocalDateTime.ofInstant(t.toInstant(), ZoneOffset.UTC) : (LocalDateTime) stored;
    }

    /** For MockMvc's {@code .with(user(...))}: the same principal a real sign-in produces. */
    protected static AppUserDetails principal(User user) {
        return new AppUserDetails(user, Instant.now());
    }
}
