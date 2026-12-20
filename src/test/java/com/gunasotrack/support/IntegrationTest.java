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

import java.time.Instant;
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

    /** For MockMvc's {@code .with(user(...))}: the same principal a real sign-in produces. */
    protected static AppUserDetails principal(User user) {
        return new AppUserDetails(user, Instant.now());
    }
}
