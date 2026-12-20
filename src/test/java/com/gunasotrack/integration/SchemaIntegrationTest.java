package com.gunasotrack.integration;

import com.gunasotrack.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Flyway schema applies cleanly, and the database itself enforces the rules (not only the Java code). */
class SchemaIntegrationTest extends IntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void flywayAppliedVersion1() {
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '1' and success = true", Integer.class);
        assertThat(applied).isEqualTo(1);
    }

    @Test
    void defaultOfficeHoursAreSundayToFridayWithSaturdayOff() {
        assertThat(jdbc.queryForObject("select count(*) from office_hours", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("select working from office_hours where day_of_week = 6", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from office_hours where working = true", Integer.class)).isEqualTo(6);
    }

    @Test
    void allTablesExist() {
        for (String table : new String[]{"users", "wards", "departments", "staff_assignments", "categories", "sla_rules",
                "office_hours", "holidays", "complaints", "complaint_history", "complaint_comments", "attachments",
                "escalations", "complaint_followers", "feedback", "notifications", "ticket_sequences",
                "idempotency_keys"}) {
            assertThat(jdbc.queryForObject("select count(*) from " + table, Integer.class)).as(table).isNotNull();
        }
    }

    @Test
    void anUnknownRoleIsRejectedByTheDatabase() {
        assertThatThrownBy(() -> jdbc.update(
                "insert into users (full_name, email, password_hash, role, created_at) values (?, ?, 'x', 'KING', current_timestamp)",
                "Bad Role", "bad-" + UUID.randomUUID() + "@test.local"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aDuplicateEmailIsRejectedByTheDatabase() {
        String email = "dup-" + UUID.randomUUID() + "@test.local";
        String sql = "insert into users (full_name, email, password_hash, role, created_at) values ('A', ?, 'x', 'CITIZEN', current_timestamp)";
        jdbc.update(sql, email);
        assertThatThrownBy(() -> jdbc.update(sql, email)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void aDepartmentHeadAssignmentCannotHaveAWardAndAnOfficerAssignmentMustHaveOne() {
        Long userId = createUser(com.gunasotrack.user.Role.DEPARTMENT_HEAD).getId();
        Long wardId = createWard().getId();
        Long departmentId = createDepartment().getId();
        String sql = "insert into staff_assignments (user_id, ward_id, department_id, role_in_assignment, active) values (?, ?, ?, ?, true)";

        assertThatThrownBy(() -> jdbc.update(sql, userId, wardId, departmentId, "HEAD")).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(sql, userId, null, departmentId, "OFFICER")).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.update(sql, userId, null, departmentId, "HEAD")).isEqualTo(1);
    }

    @Test
    void anSlaRuleVersionCannotBeUsedTwiceForTheSameCategory() {
        Long departmentId = createDepartment().getId();
        String category = "Test category " + UUID.randomUUID();
        jdbc.update("insert into categories (name, department_id, default_priority, active) values (?, ?, 'LOW', true)",
                category, departmentId);
        Long categoryId = jdbc.queryForObject("select id from categories where name = ?", Long.class, category);
        String sql = """
                insert into sla_rules (category_id, version, priority, first_response_minutes, resolution_minutes,
                                       use_business_hours, effective_from, created_at)
                values (?, ?, 'LOW', ?, ?, true, current_timestamp, current_timestamp)
                """;

        jdbc.update(sql, categoryId, 1, 60, 600);
        assertThatThrownBy(() -> jdbc.update(sql, categoryId, 1, 60, 600)).isInstanceOf(DataAccessException.class);
        // A resolution deadline shorter than the first-response deadline makes no sense.
        assertThatThrownBy(() -> jdbc.update(sql, categoryId, 2, 600, 60)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void wardNumbersMustBePositiveAndUnique() {
        int number = ThreadLocalRandom.current().nextInt(1_000, 1_000_000_000);
        jdbc.update("insert into wards (ward_no, name, active) values (?, 'W', true)", number);
        assertThatThrownBy(() -> jdbc.update("insert into wards (ward_no, name, active) values (?, 'W', true)", number))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("insert into wards (ward_no, name, active) values (0, 'W', true)"))
                .isInstanceOf(DataAccessException.class);
    }
}
