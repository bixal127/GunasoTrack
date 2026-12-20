package com.gunasotrack.integration;

import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** URL-level security, sign-in, lockout and registration, against the real application and database. */
class SecurityIntegrationTest extends IntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private StaffAssignmentRepository assignments;

    // ------------------------------------------------------------------ public and protected URLs

    @Test
    void publicPagesOpenWithoutSigningIn() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/login")).andExpect(status().isOk());
        mvc.perform(get("/register")).andExpect(status().isOk());
    }

    @Test
    void protectedPagesSendVisitorsToSignIn() throws Exception {
        mvc.perform(get("/dashboard"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void theApiAnswers401InsteadOfRedirecting() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void healthCheckIsPublic() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void onlyHealthAndInfoActuatorEndpointsAreExposed() throws Exception {
        User admin = createUser(Role.ADMIN);
        mvc.perform(get("/actuator/info")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env").with(user(principal(admin)))).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/beans").with(user(principal(admin)))).andExpect(status().isNotFound());
    }

    @Test
    void citizensCannotOpenAdminPagesOrTheAdminApi() throws Exception {
        User citizen = createUser(Role.CITIZEN);
        mvc.perform(get("/admin/users").with(user(principal(citizen)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/wards").with(user(principal(citizen)))).andExpect(status().isForbidden());
        mvc.perform(get("/staff/cases").with(user(principal(citizen)))).andExpect(status().isForbidden());
    }

    @Test
    void auditorsMayReadButNotChangeAdminData() throws Exception {
        User auditor = createUser(Role.AUDITOR);
        // Allowed through by the URL rules (the endpoint itself arrives in Phase 2, hence 404).
        mvc.perform(get("/api/v1/admin/wards").with(user(principal(auditor)))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/admin/wards").with(user(principal(auditor))).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void apiWritesWithoutACsrfTokenAreRefused() throws Exception {
        User citizen = createUser(Role.CITIZEN);
        mvc.perform(post("/api/v1/me").with(user(principal(citizen)))).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ GET /api/v1/me

    @Test
    void meDescribesTheSignedInUserAndTheirWard() throws Exception {
        User officer = createUser(Role.WARD_OFFICER);
        Ward ward = createWard();
        Department department = createDepartment();
        assignments.save(StaffAssignment.officer(officer, ward, department));

        mvc.perform(get("/api/v1/me").with(user(principal(officer))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(officer.getEmail()))
                .andExpect(jsonPath("$.role").value("WARD_OFFICER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.assignments.length()").value(1))
                .andExpect(jsonPath("$.assignments[0].role").value("OFFICER"))
                .andExpect(jsonPath("$.assignments[0].wardNo").value(ward.getWardNo()))
                .andExpect(jsonPath("$.assignments[0].departmentName").value(department.getName()));
    }

    // ------------------------------------------------------------------ sign-in and lockout

    @Test
    void signInWorksWithTheEmailInAnyCase() throws Exception {
        User citizen = createUser(Role.CITIZEN);
        mvc.perform(formLogin("/login").userParameter("email").user(citizen.getEmail().toUpperCase()).password(PASSWORD))
                .andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    void aWrongPasswordReturnsToTheSignInPage() throws Exception {
        User citizen = createUser(Role.CITIZEN);
        mvc.perform(formLogin("/login").userParameter("email").user(citizen.getEmail()).password("wrong"))
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void fiveWrongPasswordsLockTheAccountEvenAgainstTheRightPassword() throws Exception {
        User citizen = createUser(Role.CITIZEN);
        for (int i = 0; i < 5; i++) {
            mvc.perform(formLogin("/login").userParameter("email").user(citizen.getEmail()).password("wrong-" + i))
                    .andExpect(redirectedUrl("/login?error"));
        }

        mvc.perform(formLogin("/login").userParameter("email").user(citizen.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/login?locked"));
        assertThat(users.findById(citizen.getId()).orElseThrow().getLockedUntil()).isNotNull();
    }

    @Test
    void aSuccessfulSignInResetsTheFailedCount() throws Exception {
        User citizen = createUser(Role.CITIZEN);
        for (int i = 0; i < 3; i++) {
            mvc.perform(formLogin("/login").userParameter("email").user(citizen.getEmail()).password("wrong"));
        }
        mvc.perform(formLogin("/login").userParameter("email").user(citizen.getEmail()).password(PASSWORD))
                .andExpect(redirectedUrl("/dashboard"));

        assertThat(users.findById(citizen.getId()).orElseThrow().getFailedLogins()).isZero();
    }

    // ------------------------------------------------------------------ registration

    @Test
    void registrationCreatesACitizenAccount() throws Exception {
        String email = "new-" + UUID.randomUUID() + "@Test.Local";
        mvc.perform(post("/register").with(csrf())
                        .param("fullName", "Sita Sharma")
                        .param("email", email)
                        .param("phone", "9800000000")
                        .param("password", "Secret@123")
                        .param("confirmPassword", "Secret@123"))
                .andExpect(redirectedUrl("/login?registered"));

        User saved = users.findByEmail(email.toLowerCase()).orElseThrow();
        assertThat(saved.getRole()).isEqualTo(Role.CITIZEN);
        assertThat(saved.getPasswordHash()).startsWith("$2").isNotEqualTo("Secret@123");

        mvc.perform(formLogin("/login").userParameter("email").user(email).password("Secret@123"))
                .andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    void registrationRefusesAnEmailThatIsAlreadyUsed() throws Exception {
        User existing = createUser(Role.CITIZEN);
        mvc.perform(post("/register").with(csrf())
                        .param("fullName", "Someone Else")
                        .param("email", existing.getEmail())
                        .param("password", "Secret@123")
                        .param("confirmPassword", "Secret@123"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "email"));
    }

    @Test
    void registrationChecksTheFields() throws Exception {
        mvc.perform(post("/register").with(csrf())
                        .param("fullName", "")
                        .param("email", "not-an-email")
                        .param("phone", "abc")
                        .param("password", "short")
                        .param("confirmPassword", "different"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "fullName", "email", "phone", "password"));

        mvc.perform(post("/register").with(csrf())
                        .param("fullName", "Sita Sharma")
                        .param("email", "sita-" + UUID.randomUUID() + "@test.local")
                        .param("password", "Secret@123")
                        .param("confirmPassword", "Secret@124"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("form", "confirmPassword"));
    }
}
